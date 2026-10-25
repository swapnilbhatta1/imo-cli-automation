package com.autodroid.imo

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat

/**
 * FloatingOverlayService
 * Renders:
 * 1. 3-2-1 Countdown Overlay
 * 2. Floating Stop Controller Bubble showing Live Clone #, Account #, and Liked Total
 * 3. Stop Dialog with Checkpoint confirmation
 */
class FloatingOverlayService : Service() {

    companion object {
        const val ACTION_START_COUNTDOWN = "ACTION_START_COUNTDOWN"
        const val ACTION_STOP_OVERLAY = "ACTION_STOP_OVERLAY"
        const val CHANNEL_ID = "ImoAutomationChannel"

        private var currentInstance: FloatingOverlayService? = null

        fun updateStatusText(status: String) {
            currentInstance?.runOnUiThread {
                currentInstance?.statusTextView?.text = status
            }
        }

        fun notifyAutomationFinished(context: Context) {
            currentInstance?.runOnUiThread {
                Toast.makeText(context, "IMO 25 Clones Automation Finished! / সকল ক্লোন সম্পন্ন হয়েছে!", Toast.LENGTH_LONG).show()
                currentInstance?.stopSelf()
            }
        }
    }

    private lateinit var windowManager: WindowManager
    private var floatingView: View? = null
    private var countdownView: View? = null
    private var confirmDialogView: View? = null
    private var statusTextView: TextView? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        currentInstance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForegroundNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_COUNTDOWN -> showCountdownAndStart()
            ACTION_STOP_OVERLAY -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "IMO Automation Running",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AutoDroid IMO (25 Clones • Auto-Like)")
            .setContentText("Automation running with Stop & Checkpoint resume")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()

        startForeground(1001, notification)
    }

    private fun showCountdownAndStart() {
        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        val inflater = LayoutInflater.from(this)
        countdownView = inflater.inflate(R.layout.overlay_countdown, null)
        val tvNumber = countdownView!!.findViewById<TextView>(R.id.tvCountdownNumber)

        windowManager.addView(countdownView, layoutParams)

        var count = 3
        fun runNextTick() {
            if (count > 0) {
                tvNumber.text = count.toString()
                tvNumber.animate().scaleX(1.4f).scaleY(1.4f).setDuration(200).withEndAction {
                    tvNumber.animate().scaleX(1.0f).scaleY(1.0f).setDuration(600).start()
                }.start()
                count--
                mainHandler.postDelayed({ runNextTick() }, 850) // Fast 3-2-1
            } else {
                tvNumber.text = "GO!"
                mainHandler.postDelayed({
                    removeCountdownView()
                    showFloatingStopBubble()
                    ImoAccessibilityService.instance?.startWorkflow()
                }, 500)
            }
        }
        runNextTick()
    }

    private fun removeCountdownView() {
        countdownView?.let {
            try { windowManager.removeView(it) } catch (e: Exception) {}
            countdownView = null
        }
    }

    private fun showFloatingStopBubble() {
        val inflater = LayoutInflater.from(this)
        floatingView = inflater.inflate(R.layout.overlay_floating_button, null)
        statusTextView = floatingView?.findViewById(R.id.tvFloatingStatus)

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 220
        }

        val btnStopIcon = floatingView!!.findViewById<ImageView>(R.id.btnFloatingStop)
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        btnStopIcon.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (Math.abs(dx) > 10 || Math.abs(dy) > 10) {
                        isDragging = true
                        layoutParams.x = initialX + dx
                        layoutParams.y = initialY + dy
                        windowManager.updateViewLayout(floatingView, layoutParams)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        showStopConfirmationDialog()
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(floatingView, layoutParams)
    }

    private fun showStopConfirmationDialog() {
        if (confirmDialogView != null) return

        val inflater = LayoutInflater.from(this)
        confirmDialogView = inflater.inflate(R.layout.overlay_stop_confirm_dialog, null)

        val dialogParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        val btnYesStop = confirmDialogView!!.findViewById<Button>(R.id.btnConfirmYes)
        val btnCancel = confirmDialogView!!.findViewById<Button>(R.id.btnConfirmCancel)

        btnYesStop.setOnClickListener {
            ImoAccessibilityService.stopAutomation(applicationContext)
            Toast.makeText(this, "Progress Saved! Next run will resume from this exact spot.", Toast.LENGTH_LONG).show()
            removeConfirmDialog()
            stopSelf()
        }

        btnCancel.setOnClickListener {
            removeConfirmDialog()
        }

        windowManager.addView(confirmDialogView, dialogParams)
    }

    private fun removeConfirmDialog() {
        confirmDialogView?.let {
            try { windowManager.removeView(it) } catch (e: Exception) {}
            confirmDialogView = null
        }
    }

    private fun runOnUiThread(action: () -> Unit) {
        mainHandler.post(action)
    }

    override fun onDestroy() {
        super.onDestroy()
        currentInstance = null
        removeCountdownView()
        removeConfirmDialog()
        floatingView?.let {
            try { windowManager.removeView(it) } catch (e: Exception) {}
            floatingView = null
        }
    }
}
