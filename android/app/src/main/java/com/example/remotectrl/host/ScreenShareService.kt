package com.example.remotectrl.host

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import androidx.core.app.NotificationCompat
import com.example.remotectrl.MainActivity
import com.example.remotectrl.R
import com.example.remotectrl.util.GestureBus
import com.example.remotectrl.util.HostSignalingHolder
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * 运行在"被控制手机"上的前台服务。
 *
 * 职责:
 *  - 使用 MediaProjection 持续截取屏幕帧, 压缩为 JPEG, 通过 WebSocket 发送给服务器(再转发给控制端)
 *  - 接收控制端发来的 touch_event 指令, 转交给 RemoteGestureService 执行
 *  - 始终显示一个不可关闭的通知, 并提供"停止共享"按钮(Android 系统要求, 不能移除/隐藏)
 */
class ScreenShareService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_PAIRING_CODE = "extra_pairing_code"
        const val ACTION_STOP = "action_stop_sharing"
        private const val NOTIF_CHANNEL_ID = "screen_share_channel"
        private const val NOTIF_ID = 1001
        private const val JPEG_QUALITY = 40
        private const val TARGET_FPS = 8
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var lastFrameTime = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSharingAndSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIF_ID, buildNotification())

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)

        if (resultCode == Activity.RESULT_OK && resultData != null) {
            startCapture(resultCode, resultData)
        }

        listenForTouchEvents()

        return START_REDELIVER_INTENT
    }

    private fun startCapture(resultCode: Int, resultData: Intent) {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mgr.getMediaProjection(resultCode, resultData)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager().defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        imageReader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2)

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "RemoteCtrlCapture",
            width, height, density,
            android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface, null, null
        )

        imageReader!!.setOnImageAvailableListener({ reader ->
            val now = System.currentTimeMillis()
            if (now - lastFrameTime < 1000 / TARGET_FPS) {
                // 丢帧以控制帧率/流量
                reader.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            lastFrameTime = now
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val bitmap = imageToBitmap(image, width, height)
                val jpegBytes = ByteArrayOutputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)
                    it.toByteArray()
                }
                HostSignalingHolder.client?.sendBinary(jpegBytes.toByteString())
                bitmap.recycle()
            } finally {
                image.close()
            }
        }, null)
    }

    private fun imageToBitmap(image: android.media.Image, width: Int, height: Int): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width
        val bitmap = Bitmap.createBitmap(
            width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)
        return if (bitmap.width != width) Bitmap.createBitmap(bitmap, 0, 0, width, height) else bitmap
    }

    private fun windowManager() = getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager

    /**
     * 注意: 来自控制端的 touch_event 指令实际是在
     * HostPairingActivity.handleMessage() 的 "touch_event" 分支里被接收,
     * 并转发到 GestureBus -> RemoteGestureService 执行的,
     * 因为该连接(HostSignalingHolder.client)的消息回调是在那里注册的。
     * 这里保留此方法仅作为说明占位, 无需额外实现。
     */
    private fun listenForTouchEvents() {}

    private fun buildNotification(): Notification {
        val channel = NotificationChannel(
            NOTIF_CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(true)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)

        val stopIntent = Intent(this, ScreenShareService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val contentIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_sharing_title))
            .setContentText(getString(R.string.notif_sharing_text))
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true) // 用户无法直接滑掉通知, 只能点击下方按钮停止
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopPendingIntent)
            .build()
    }

    private fun stopSharingAndSelf() {
        HostSignalingHolder.client?.send(JSONObject().apply { put("type", "end_session") })
        HostSignalingHolder.client?.close()
        HostSignalingHolder.client = null
        virtualDisplay?.release()
        mediaProjection?.stop()
        imageReader?.close()
        GestureBus.clearListener()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * 当用户把 App 从"最近任务"列表中划掉时触发。
     * 我们不在这里停止共享 —— 共享应当继续运行在后台,
     * 直到用户点击通知栏里的"停止共享"按钮,或对方结束会话。
     * 这里只是确保前台服务 + 通知本身不会被系统连带清理掉。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // 重新发一次前台通知,防止部分厂商 ROM 在任务移除时把服务降级
        startForeground(NOTIF_ID, buildNotification())
    }

    override fun onDestroy() {
        super.onDestroy()
        virtualDisplay?.release()
        mediaProjection?.stop()
        imageReader?.close()
    }
}
