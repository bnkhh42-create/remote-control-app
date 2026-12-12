package com.example.remotectrl.util

/**
 * 简单的静态持有者, 用于把 ViewerConnectActivity 中已建立好的 WebSocket 连接
 * 传递给 ViewerActivity,避免断开重连。
 */
object SignalingHolder {
    var client: SignalingClient? = null
    var pairingCode: String? = null
}
