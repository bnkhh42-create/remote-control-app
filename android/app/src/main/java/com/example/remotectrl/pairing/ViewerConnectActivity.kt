package com.example.remotectrl.pairing

import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.remotectrl.R
import com.example.remotectrl.databinding.ActivityViewerConnectBinding
import com.example.remotectrl.util.SignalingHolder
import com.example.remotectrl.util.SignalingClient
import com.example.remotectrl.viewer.ViewerActivity
import com.google.zxing.integration.android.IntentIntegrator
import org.json.JSONObject

/**
 * 控制端: 输入 6 位配对码,或扫描对方屏幕上显示的二维码。
 */
class ViewerConnectActivity : AppCompatActivity() {

    private lateinit var binding: ActivityViewerConnectBinding
    private lateinit var signalingClient: SignalingClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityViewerConnectBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnConnectCode.setOnClickListener {
            val code = binding.codeInput.text.toString().trim()
            if (code.length == 6) {
                requestConnection(code)
            }
        }

        binding.btnScanQr.setOnClickListener {
            IntentIntegrator(this)
                .setOrientationLocked(true)
                .setPrompt("请扫描对方设备上的二维码")
                .initiateScan()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        val result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (result?.contents != null) {
            // 二维码内容格式: wss://.../#123456
            val code = result.contents.substringAfterLast("#")
            if (code.length == 6) requestConnection(code)
        } else {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    private fun requestConnection(code: String) {
        binding.statusText.setText(R.string.viewer_connect_waiting)
        signalingClient = SignalingClient(
            onJsonMessage = { msg -> runOnUiThread { handleMessage(code, msg) } },
            onOpen = {
                val deviceName = Build.MANUFACTURER + " " + Build.MODEL
                signalingClient.send(JSONObject().apply {
                    put("type", "viewer_request")
                    put("code", code)
                    put("deviceName", deviceName)
                })
            }
        )
        signalingClient.connect()
    }

    private fun handleMessage(code: String, msg: JSONObject) {
        when (msg.optString("type")) {
            "waiting_for_approval" -> {
                binding.statusText.setText(R.string.viewer_connect_waiting)
            }
            "connected" -> {
                // 把已连接的信令客户端交给 ViewerActivity 继续使用,避免重复连接
                SignalingHolder.client = signalingClient
                SignalingHolder.pairingCode = code
                startActivity(android.content.Intent(this, ViewerActivity::class.java))
                finish()
            }
            "error" -> {
                binding.statusText.text = getString(
                    R.string.viewer_connect_failed,
                    msg.optString("message")
                )
            }
        }
    }
}
