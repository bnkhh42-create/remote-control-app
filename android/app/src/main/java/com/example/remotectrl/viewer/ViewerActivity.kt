package com.example.remotectrl.viewer

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.remotectrl.R
import com.example.remotectrl.databinding.ActivityViewerBinding
import com.example.remotectrl.util.SignalingHolder
import org.json.JSONObject

/**
 * 控制端: 显示远程屏幕画面(持续接收 JPEG 帧), 并把本地触摸事件
 * 转换成 0~1 归一化坐标, 发送给对方执行。
 */
class ViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityViewerBinding
    private var downX = 0f
    private var downY = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        Toast.makeText(this, R.string.viewer_connected_toast, Toast.LENGTH_SHORT).show()

        val client = SignalingHolder.client
        if (client == null) {
            finish()
            return
        }

        // 复用已建立的连接, 增加对二进制帧 / 后续 JSON 消息的处理。
        // (简化实现: SignalingClient 的回调在构造时绑定, 这里通过重新赋值其字段来扩展)
        attachHandlers()

        binding.remoteScreenView.setOnTouchListener { _, event -> handleTouch(event); true }
        binding.btnDisconnect.setOnClickListener {
            SignalingHolder.client?.send(JSONObject().apply { put("type", "end_session") })
            finish()
        }
    }

    private fun attachHandlers() {
        val client = SignalingHolder.client ?: return
        client.onBinaryMessage = { bytes -> onFrameReceived(bytes.toByteArray()) }
        client.onJsonMessage = { msg ->
            runOnUiThread {
                when (msg.optString("type")) {
                    "session_ended" -> {
                        Toast.makeText(this, R.string.session_ended_viewer, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            }
        }
    }

    private fun handleTouch(event: MotionEvent) {
        val vw = binding.remoteScreenView.width.toFloat()
        val vh = binding.remoteScreenView.height.toFloat()
        if (vw <= 0 || vh <= 0) return
        val nx = (event.x / vw).coerceIn(0f, 1f)
        val ny = (event.y / vh).coerceIn(0f, 1f)

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = nx
                downY = ny
            }
            MotionEvent.ACTION_UP -> {
                val dx = Math.abs(nx - downX)
                val dy = Math.abs(ny - downY)
                val client = SignalingHolder.client ?: return
                if (dx < 0.02f && dy < 0.02f) {
                    client.send(JSONObject().apply {
                        put("type", "touch_event")
                        put("data", JSONObject().apply {
                            put("action", "tap")
                            put("x", nx)
                            put("y", ny)
                        })
                    })
                } else {
                    client.send(JSONObject().apply {
                        put("type", "touch_event")
                        put("data", JSONObject().apply {
                            put("action", "swipe")
                            put("x1", downX)
                            put("y1", downY)
                            put("x2", nx)
                            put("y2", ny)
                            put("durationMs", 200)
                        })
                    })
                }
            }
        }
    }

    fun onFrameReceived(jpegBytes: ByteArray) {
        val bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
        runOnUiThread { binding.remoteScreenView.setImageBitmap(bmp) }
    }

    override fun onDestroy() {
        super.onDestroy()
        SignalingHolder.client?.close()
        SignalingHolder.client = null
    }
}
