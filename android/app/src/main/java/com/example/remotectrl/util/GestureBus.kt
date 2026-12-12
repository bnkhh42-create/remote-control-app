package com.example.remotectrl.util

import org.json.JSONObject

/**
 * 简单的进程内事件总线: ScreenShareService 收到远程触摸指令(JSON)后,
 * 通过这里转交给 RemoteGestureService 执行真正的手势派发。
 * (同一进程内的两个 Service 之间通信,避免引入额外的 AIDL/Binder 复杂度。)
 */
object GestureBus {
    private var listener: ((JSONObject) -> Unit)? = null

    fun setListener(l: (JSONObject) -> Unit) {
        listener = l
    }

    fun clearListener() {
        listener = null
    }

    fun dispatch(data: JSONObject) {
        listener?.invoke(data)
    }
}
