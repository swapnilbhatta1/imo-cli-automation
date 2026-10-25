package com.autodroid.imo

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var btnToggleAccessibility: Button
    private lateinit var btnToggleOverlay: Button
    private lateinit var btnStartAutomation: Button
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var tvOverlayStatus: TextView

    private lateinit var cardResumeCheckpoint: LinearLayout
    private lateinit var tvCheckpointInfo: TextView
    private lateinit var btnResetCheckpoint: Button

    private lateinit var etMultiSpacePackage: EditText
    private lateinit var etClonePrefix: EditText
    private lateinit var etPinnedChatName: EditText
    private lateinit var etStopKeyword: EditText
    private lateinit var cbAutoLike: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initViews()
        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatuses()
        checkExistingCheckpoint()
    }

    private fun initViews() {
        btnToggleAccessibility = findViewById(R.id.btnToggleAccessibility)
        btnToggleOverlay = findViewById(R.id.btnToggleOverlay)
        btnStartAutomation = findViewById(R.id.btnStartAutomation)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)

        cardResumeCheckpoint = findViewById(R.id.cardResumeCheckpoint)
        tvCheckpointInfo = findViewById(R.id.tvCheckpointInfo)
        btnResetCheckpoint = findViewById(R.id.btnResetCheckpoint)

        etMultiSpacePackage = findViewById(R.id.etMultiSpacePackage)
        etClonePrefix = findViewById(R.id.etClonePrefix)
        etPinnedChatName = findViewById(R.id.etPinnedChatName)
        etStopKeyword = findViewById(R.id.etStopKeyword)
        cbAutoLike = findViewById(R.id.cbAutoLike)

        etMultiSpacePackage.setText("com.excelliance.multiaccounts")
        etClonePrefix.setText("imo")
        etPinnedChatName.setText("VIP Pinned Chat")
        etStopKeyword.setText("STOP")
        cbAutoLike.isChecked = true
    }

    private fun setupListeners() {
        btnToggleAccessibility.setOnClickListener {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            startActivity(intent)
            Toast.makeText(this, "Find 'AutoDroid IMO Service' and turn it ON", Toast.LENGTH_LONG).show()
        }

        btnToggleOverlay.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        btnResetCheckpoint.setOnClickListener {
            ImoAccessibilityService.clearCheckpoint(this)
            cardResumeCheckpoint.visibility = View.GONE
            Toast.makeText(this, "Checkpoint reset. Will start from Clone #1", Toast.LENGTH_SHORT).show()
        }

        btnStartAutomation.setOnClickListener {
            if (!isAccessibilityServiceEnabled()) {
                Toast.makeText(this, "Please enable Accessibility Permission first!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!canDrawOverlays()) {
                Toast.makeText(this, "Please enable Floating Overlay Permission first!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            ImoAccessibilityService.targetMultiSpacePackage = etMultiSpacePackage.text.toString().trim()
            ImoAccessibilityService.clonePrefix = etClonePrefix.text.toString().trim()
            ImoAccessibilityService.pinnedChatName = etPinnedChatName.text.toString().trim()
            ImoAccessibilityService.stopKeyword = etStopKeyword.text.toString().trim()
            ImoAccessibilityService.autoLike = cbAutoLike.isChecked

            val overlayIntent = Intent(this, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_START_COUNTDOWN
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(overlayIntent)
            } else {
                startService(overlayIntent)
            }

            moveTaskToBack(true)
        }
    }

    private fun checkExistingCheckpoint() {
        val checkpoint = ImoAccessibilityService.getCheckpoint(this)
        if (checkpoint != null) {
            val (cloneIdx, accIdx, liked) = checkpoint
            cardResumeCheckpoint.visibility = View.VISIBLE
            tvCheckpointInfo.text = "Resume Spot: Clone #${cloneIdx + 1}, Account #${accIdx + 1} (Liked: $liked)"
        } else {
            cardResumeCheckpoint.visibility = View.GONE
        }
    }

    private fun updatePermissionStatuses() {
        val hasAccessibility = isAccessibilityServiceEnabled()
        val hasOverlay = canDrawOverlays()

        tvAccessibilityStatus.text = if (hasAccessibility) "Granted" else "Grant"
        tvAccessibilityStatus.setTextColor(if (hasAccessibility) 0xFF10B981.toInt() else 0xFFEF4444.toInt())

        tvOverlayStatus.text = if (hasOverlay) "Granted" else "Grant"
        tvOverlayStatus.setTextColor(if (hasOverlay) 0xFF10B981.toInt() else 0xFFEF4444.toInt())

        btnStartAutomation.isEnabled = hasAccessibility && hasOverlay
        btnStartAutomation.alpha = if (hasAccessibility && hasOverlay) 1.0f else 0.5f
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expectedServiceName = "$packageName/${ImoAccessibilityService::class.java.canonicalName}"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.contains(expectedServiceName) || ImoAccessibilityService.instance != null
    }

    private fun canDrawOverlays(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
    }
}
