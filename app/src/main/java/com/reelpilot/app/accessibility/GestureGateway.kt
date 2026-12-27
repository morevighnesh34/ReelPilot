package com.reelpilot.app.accessibility

data class ActionResult(val success: Boolean, val message: String) {
    companion object {
        fun ok(message: String) = ActionResult(true, message)
        fun error(message: String) = ActionResult(false, message)
    }
}

interface GestureGateway {
    val connected: Boolean
    suspend fun swipeNext(automatic: Boolean = false): ActionResult
    suspend fun swipePrevious(): ActionResult
    fun back(): ActionResult
    fun play(): ActionResult
}
