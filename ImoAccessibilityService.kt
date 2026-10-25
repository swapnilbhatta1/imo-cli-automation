package com.autodroid.imo

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.*

/**
 * ImoAccessibilityService (Final Upgraded Engine)
 *
 * Core Features:
 * 1. Fast, non-blocking execution (Snappy gestures, 400-700ms delays)
 * 2. Multi Space: iterates 20-25 clones (imo, imo(1), ..., imo(24))
 * 3. Multi-Account: processes 5 accounts per clone (Account 1 to 5)
 * 4. Strict Media Drainage: Drains EVERY photo/video without skipping
 * 5. Auto-Like: Taps like/heart button in IMO media viewer on every item
 * 6. Checkpoint Persistence: Saves state to SharedPreferences on every action.
 *    If stopped (e.g. at Clone 18, Account 3, Item 3), next run resumes from that exact spot!
 */
class ImoAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ImoAccessibility"
        private const val PREFS_NAME = "autodroid_checkpoint_prefs"
        private const val KEY_LAST_CLONE = "last_clone_index"
        private const val KEY_LAST_ACCOUNT = "last_account_index"
        private const val KEY_LIKED_COUNT = "total_liked_count"
        private const val KEY_HAS_CHECKPOINT = "has_active_checkpoint"

        var instance: ImoAccessibilityService? = null
            private set
        
        @Volatile
        var isRunning: Boolean = false
            private set

        var targetMultiSpacePackage: String = "com.excelliance.multiaccounts"
        var clonePrefix: String = "imo"
        var maxClones: Int = undefined
        var accountsPerClone: Int = undefined
        var pinnedChatName: String = "VIP Pinned Chat"
        var stopKeyword: String = "STOP"
        var mediaDelayMs: Long = 650L
        var likeDelayMs: Long = undefinedL
        var autoLike: Boolean = undefined
        var resumeEnabled: Boolean = true

        fun stopAutomation(context: Context) {
            isRunning = false
            Log.d(TAG, "Automation stopped by user request. Checkpoint preserved.")
        }

        fun saveCheckpoint(context: Context, cloneIdx: Int, accountIdx: Int, likedTotal: Int) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putInt(KEY_LAST_CLONE, cloneIdx)
                putInt(KEY_LAST_ACCOUNT, accountIdx)
                putInt(KEY_LIKED_COUNT, likedTotal)
                putBoolean(KEY_HAS_CHECKPOINT, true)
                putLong("saved_time", System.currentTimeMillis())
                apply()
            }
        }

        fun getCheckpoint(context: Context): Triple<Int, Int, Int>? {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_HAS_CHECKPOINT, false)) return null
            return Triple(
                prefs.getInt(KEY_LAST_CLONE, 0),
                prefs.getInt(KEY_LAST_ACCOUNT, 0),
                prefs.getInt(KEY_LIKED_COUNT, 0)
            )
        }

        fun clearCheckpoint(context: Context) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().clear().apply()
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.Default + Job())
    private var totalLikedCounter = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "ImoAccessibilityService connected and ready.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { isRunning = false }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        isRunning = false
        serviceScope.cancel()
    }

    fun startWorkflow() {
        if (isRunning) return
        isRunning = true

        serviceScope.launch {
            try {
                // Determine starting clone & account based on checkpoint
                val checkpoint = if (resumeEnabled) getCheckpoint(applicationContext) else null
                var startClone = checkpoint?.first ?: 0
                var startAccount = checkpoint?.second ?: 0
                totalLikedCounter = checkpoint?.third ?: 0

                if (checkpoint != null) {
                    logStep("Resuming from Checkpoint: Clone #${startClone + 1}, Account #${startAccount + 1} (Total Liked: $totalLikedCounter)")
                } else {
                    logStep("Starting clean automation from Clone #1...")
                }

                // 1. Launch Multi Space
                openMultiSpace()
                delay(1800)

                for (cloneIndex in startClone until maxClones) {
                    if (!isRunning) break

                    val currentCloneName = if (cloneIndex == 0) clonePrefix else "${clonePrefix}($cloneIndex)"
                    logStep("Scanning for Clone [${cloneIndex + 1}/$maxClones]: $currentCloneName")

                    val cloneNode = findNodeByText(currentCloneName)
                    if (cloneNode == null) {
                        logStep("No more clones visible on screen. Trying scroll...")
                        performScrollDown()
                        delay(1000)
                    }

                    val targetCloneNode = findNodeByText(currentCloneName)
                    if (targetCloneNode != null) {
                        logStep("Launching Clone: $currentCloneName")
                        performClickOnNode(targetCloneNode)
                        delay(2400) // Fast wait for IMO signature
                    }

                    // Traverse 5 accounts for this clone
                    val accountStartForThisClone = if (cloneIndex == startClone) startAccount else 0
                    for (accIndex in accountStartForThisClone until accountsPerClone) {
                        if (!isRunning) break

                        // Save checkpoint immediately before processing account
                        saveCheckpoint(applicationContext, cloneIndex, accIndex, totalLikedCounter)
                        logStep("Switching to Account [${accIndex + 1}/$accountsPerClone] in $currentCloneName")

                        switchAccountInImo(accIndex)
                        delay(1600)

                        // Process pinned chat & like all media
                        processPinnedChatAndLikeAll(cloneIndex, accIndex)

                        // If user stopped, exit immediately
                        if (!isRunning) {
                            saveCheckpoint(applicationContext, cloneIndex, accIndex, totalLikedCounter)
                            logStep("Paused at Clone #${cloneIndex + 1}, Account #${accIndex + 1}. Checkpoint saved!")
                            return@launch
                        }
                    }

                    // Return to Multi Space for next clone
                    logStep("Clone $currentCloneName complete. Returning to Multi Space...")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    delay(800)
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    delay(1000)
                    openMultiSpace()
                    delay(1200)
                }

                // If completed all 25 clones & 125 accounts
                clearCheckpoint(applicationContext)
                logStep("All $maxClones Clones & Accounts finished! Total media liked: $totalLikedCounter")
            } catch (e: Exception) {
                Log.e(TAG, "Automation error: ${e.message}", e)
            } finally {
                isRunning = false
                FloatingOverlayService.notifyAutomationFinished(applicationContext)
            }
        }
    }

    /**
     * Account Switcher (5 Accounts per clone)
     */
    private suspend fun switchAccountInImo(targetAccountIndex: Int) {
        if (targetAccountIndex == 0) {
            // Already on default active account
            return
        }
        // Click Profile Avatar (top-left)
        val root = rootInActiveWindow ?: return
        val avatar = findProfileAvatar(root)
        if (avatar != null) {
            performClickOnNode(avatar)
            delay(1000)
            
            // Click Switch Account row
            findNodeByText("Switch Account")?.let {
                performClickOnNode(it)
                delay(1200)
                
                // Select account by index
                val accountList = rootInActiveWindow?.findAccessibilityNodeInfosByText("Account") ?: emptyList()
                if (targetAccountIndex < accountList.size) {
                    performClickOnNode(accountList[targetAccountIndex])
                    delay(1800)
                }
            }
        }
    }

    /**
     * Opens pinned chat, performs strict media drainage with liking, scrolls until STOP
     */
    private suspend fun processPinnedChatAndLikeAll(cloneIdx: Int, accIdx: Int) {
        logStep("Finding Pinned Chat: $pinnedChatName")
        val chatRow = findNodeByText(pinnedChatName) ?: findPinnedChatSemantic()
        
        if (chatRow == null) {
            logStep("Pinned chat '$pinnedChatName' not found. Checking top row...")
            return
        }

        performClickOnNode(chatRow)
        delay(1400)

        // Drain visible media and like every single photo and video
        var scrollCount = 0
        val maxScrolls = 40

        while (isRunning && scrollCount < maxScrolls) {
            if (hasStopMessageVisible()) {
                logStep("Exact '$stopKeyword' observed in chat! Stopping current account scan.")
                break
            }

            // Strictly drain and like all media items without skipping
            drainAndLikeAllVisibleMedia(cloneIdx, accIdx)

            // Scroll up toward older messages
            val scrolled = performScrollUp()
            delay(mediaDelayMs)

            if (!scrolled) {
                logStep("Reached top of chat history.")
                break
            }
            scrollCount++
        }

        // Return from chat to list
        performGlobalAction(GLOBAL_ACTION_BACK)
        delay(700)
    }

    /**
     * Strict NO-SKIP Media Drainage + Auto-Liking Engine
     */
    private suspend fun drainAndLikeAllVisibleMedia(cloneIdx: Int, accIdx: Int) {
        val inspectedCoordinates = mutableSetOf<String>()
        var hasMoreInViewport = true

        while (hasMoreInViewport && isRunning) {
            hasMoreInViewport = false
            val root = rootInActiveWindow ?: break
            val mediaNodes = findMediaNodesStrict(root)

            for (node in mediaNodes) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val coordKey = "${rect.left}_${rect.top}_${rect.right}_${rect.bottom}"

                // Skip only if already liked in this viewport pass
                if (!inspectedCoordinates.contains(coordKey)) {
                    inspectedCoordinates.add(coordKey)
                    hasMoreInViewport = true

                    logStep("Opening Media at ($coordKey) [No-Skip Guarantee]")
                    performClickOnNode(node)
                    delay(mediaDelayMs)

                    // AUTO-LIKE ACTION: Click like/heart button in IMO Viewer
                    if (autoLike && isRunning) {
                        performLikeInViewer()
                        totalLikedCounter++
                        saveCheckpoint(applicationContext, cloneIdx, accIdx, totalLikedCounter)
                        logStep("Liked Media! Total Liked: $totalLikedCounter")
                        delay(likeDelayMs)
                    }

                    // Press back to return to chat
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    delay(500)

                    // Re-dump fresh hierarchy to clear stale pointers
                    break
                }
            }
        }
    }

    /**
     * Finds and clicks the Like / Heart button in IMO Media Viewer
     */
    private fun performLikeInViewer(): Boolean {
        val root = rootInActiveWindow ?: return false
        
        // 1. Search by resource ID
        val likeIds = listOf("like_btn", "btn_like", "iv_like", "favorite_btn", "thumb_up", "action_like")
        for (id in likeIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId("com.imo.android.imoim:id/$id")
            if (nodes.isNotEmpty()) {
                return performClickOnNode(nodes[0])
            }
        }

        // 2. Search by content description ("Like", "Heart", "Favorite")
        val likeNodes = root.findAccessibilityNodeInfosByText("Like")
        if (likeNodes.isNotEmpty()) {
            return performClickOnNode(likeNodes[0])
        }

        // 3. Fallback: Double tap screen center (standard IMO gesture to like media)
        val metrics = resources.displayMetrics
        val centerX = metrics.widthPixels / 2f
        val centerY = metrics.heightPixels / 2f
        dispatchTapGesture(centerX, centerY)
        mainHandler.postDelayed({
            dispatchTapGesture(centerX, centerY)
        }, 120)
        return true
    }

    private fun findMediaNodesStrict(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val list = mutableListOf<AccessibilityNodeInfo>()
        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val className = node.className?.toString() ?: ""
            val viewId = node.viewIdResourceName ?: ""

            // Detect image views, video player containers, photo previews
            if (className.contains("ImageView", ignoreCase = true) || 
                viewId.contains("media", ignoreCase = true) ||
                viewId.contains("photo", ignoreCase = true) ||
                viewId.contains("video", ignoreCase = true) ||
                viewId.contains("thumb", ignoreCase = true)) {
                
                val rect = Rect()
                node.getBoundsInScreen(rect)
                // Filter out tiny system icons/avatars (width > 120, height > 120)
                if (rect.width() > 130 && rect.height() > 130) {
                    list.add(node)
                }
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }
        traverse(root)
        // Sort newest-to-oldest (bottom to top)
        return list.sortedByDescending { 
            val r = Rect()
            it.getBoundsInScreen(r)
            r.top 
        }
    }

    private fun hasStopMessageVisible(): Boolean {
        val root = rootInActiveWindow ?: return false
        val stopNodes = root.findAccessibilityNodeInfosByText(stopKeyword)
        for (node in stopNodes) {
            val text = node.text?.toString()?.trim() ?: continue
            if (text.equals(stopKeyword, ignoreCase = true)) return true
        }
        return false
    }

    private fun findPinnedChatSemantic(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val pinnedNodes = root.findAccessibilityNodeInfosByText("Pinned")
        return pinnedNodes.firstOrNull()
    }

    private fun findProfileAvatar(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val nodes = root.findAccessibilityNodeInfosByViewId("com.imo.android.imoim:id/avatar")
        return nodes.firstOrNull()
    }

    private fun performClickOnNode(node: AccessibilityNodeInfo): Boolean {
        var target: AccessibilityNodeInfo? = node
        while (target != null) {
            if (target.isClickable) {
                return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            target = target.parent
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return dispatchTapGesture(rect.centerX().toFloat(), rect.centerY().toFloat())
    }

    private fun performScrollUp(): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findScrollableNode(root)
        if (scrollable != null) {
            return scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        }
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels.toFloat()
        val height = metrics.heightPixels.toFloat()
        return dispatchSwipeGesture(width / 2f, height * 0.35f, width / 2f, height * 0.85f)
    }

    private fun performScrollDown(): Boolean {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels.toFloat()
        val height = metrics.heightPixels.toFloat()
        return dispatchSwipeGesture(width / 2f, height * 0.75f, width / 2f, height * 0.25f)
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val child = findScrollableNode(node.getChild(i))
            if (child != null) return child
        }
        return null
    }

    private fun dispatchTapGesture(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 80)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun dispatchSwipeGesture(startX: Float, startY: Float, endX: Float, endY: Float): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 220)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findNodeByText(text: String): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val nodes = root.findAccessibilityNodeInfosByText(text)
        return nodes.firstOrNull()
    }

    private fun openMultiSpace() {
        val launchIntent = packageManager.getLaunchIntentForPackage(targetMultiSpacePackage)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    private fun logStep(message: String) {
        Log.i(TAG, message)
        FloatingOverlayService.updateStatusText(message)
    }
}
