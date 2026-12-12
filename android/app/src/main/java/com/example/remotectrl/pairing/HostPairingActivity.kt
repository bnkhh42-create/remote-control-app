package com.example.remotectrl.pairing

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.remotectrl.R
import com.example.remotectrl.accessibility.RemoteGestureService
import com.example.remotectrl.databinding.ActivityHostPairingBinding
import com.example.remotectrl.host.ScreenShareService
import com.example.remotectrl.util.HostSignalingHolder
import com.example.remotectrl.util.ServerConfig
import com.example.remotectrl.util.SignalingClient
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.json.JSONObject

class HostPairingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHostPairingBinding
    private lateinit var signalingClient: SignalingClient
    private var pairingCode: String? = null
    private var pendingProjectionLaunch = false

    private val projectionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            // 用户已授予屏幕录制权限 -> 启动前台服务开始推流
            val intent = Intent(this, ScreenShareService::class.java).apply {
                putExtra(ScreenShareService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenShareService.EXTRA_RESULT_DATA, result.data)
                putExtra(ScreenShareService.EXTRA_PAIRING_CODE, pairingCode)
            }
            ContextCompat.startForegroundService(this, intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHostPairingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        checkAccessibilityServiceEnabled()
        requestIgnoreBatteryOptimization()
        connectAndRegister()
    }

    /**
     * 询问用户是否把本 App 加入电池优化白名单,
     * 这样即使用户退出 App(或系统长时间后台),共享服务也不容易被系统杀掉。
     * 这是一次性的、用户可见的系统弹窗,用户可以选择"暂不设置"。
     */
    private fun requestIgnoreBatteryOptimization() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) return

        AlertDialog.Builder(this)
            .setTitle(R.string.perm_battery_title)
            .setMessage(R.string.perm_battery_message)
            .setPositiveButton(R.string.perm_battery_allow) { _, _ ->
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
            .setNegativeButton(R.string.perm_battery_skip, null)
            .show()
    }

    private fun checkAccessibilityServiceEnabled() {
        if (!RemoteGestureService.isEnabled(this)) {
            AlertDialog.Builder(this)
                .setMessage(R.string.perm_need_accessibility)
                .setPositiveButton(R.string.perm_open_settings) { _, _ ->
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setCancelable(true)
                .show()
        }
    }

    private fun connectAndRegister() {
        signalingClient = SignalingClient(
            onJsonMessage = { msg -> runOnUiThread { handleMessage(msg) } },
            onOpen = {
                val deviceName = Build.MANUFACTURER + " " + Build.MODEL
                signalingClient.send(JSONObject().apply {
                    put("type", "host_register")
                    put("deviceName", deviceName)
                })
            },
            onFailure = { }
        )
        HostSignalingHolder.client = signalingClient
        signalingClient.connect()
    }

    private fun handleMessage(msg: JSONObject) {
        when (msg.optString("type")) {
            "host_registered" -> {
                pairingCode = msg.optString("code")
                showCode(pairingCode!!)
            }
            "approval_request" -> {
                val viewerInfo = msg.optJSONObject("viewerInfo")
                val name = viewerInfo?.optString("deviceName") ?: "未知设备"
                showApprovalDialog(name)
            }
            "viewer_auto_connected" -> {
                // 已记住的设备自动连入,仍需本机真正授予屏幕录制 + 开始推流
                launchProjectionRequest()
            }
            "viewer_disconnected" -> {
                binding.statusText.setText(R.string.host_pairing_waiting)
            }
            "touch_event" -> {
                // 转发给无障碍服务执行真正的点击/滑动
                msg.optJSONObject("data")?.let {
                    com.example.remotectrl.util.GestureBus.dispatch(it)
                }
            }
            "session_ended" -> {
                stopService(Intent(this, ScreenShareService::class.java))
                finish()
            }
        }
    }

    private fun showApprovalDialog(viewerName: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.approval_dialog_title)
            .setMessage(getString(R.string.approval_dialog_message, viewerName))
            .setPositiveButton(R.string.approval_dialog_allow) { _, _ ->
                respondApproval(true, remember = false)
            }
            .setNegativeButton(R.string.approval_dialog_deny) { _, _ ->
                respondApproval(false, remember = false)
            }
            .setNeutralButton(R.string.approval_dialog_remember) { _, _ ->
                respondApproval(true, remember = true)
            }
            .setCancelable(false)
            .show()
    }

    private fun respondApproval(approved: Boolean, remember: Boolean) {
        signalingClient.send(JSONObject().apply {
            put("type", "host_approval_response")
            put("approved", approved)
            put("remember", remember)
        })
        if (approved) {
            launchProjectionRequest()
        }
    }

    private fun launchProjectionRequest() {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    private fun showCode(code: String) {
        binding.codeText.text = TextUtils.join(" ", code.map { it })
        binding.qrImage.setImageBitmap(generateQr("${ServerConfig.SERVER_URL}#$code"))
    }

    private fun generateQr(content: String): Bitmap {
        val size = 600
        val bitMatrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (bitMatrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            }
        }
        return bmp
    }

    override fun onDestroy() {
        super.onDestroy()
        // 注意: 不在这里关闭连接 —— 一旦屏幕共享开始,
        // ScreenShareService 会继续使用同一条 HostSignalingHolder.client 连接推流,
        // 即使本 Activity 被销毁(例如用户按返回键)共享仍应继续,
        // 直到用户在通知栏点击"停止共享"。
    }
}
