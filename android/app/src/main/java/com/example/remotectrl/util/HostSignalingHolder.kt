package com.example.remotectrl.util

/**
 * 主机端(被控制手机)在 HostPairingActivity 中建立的 WebSocket 连接,
 * 在用户批准连接后由 ScreenShareService 继续复用同一条连接发送屏幕帧,
 * 不需要重新连接/重新生成配对码。
 */
object HostSignalingHolder {
    var client: SignalingClient? = null
}
