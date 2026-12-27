package com.dlawregiets.baassh.core.security

class LockWindow(
    private val timeoutMs: Long = 5 * 60 * 1000L,
    private val now: () -> Long,
) {
    private var deadline: Long? = null

    fun begin(timeoutMs: Long = this.timeoutMs) {
        deadline = now() + timeoutMs
    }

    fun end() {
        deadline = null
    }

    fun isActive(): Boolean {
        val until = deadline ?: return false
        return now() <= until
    }

    fun relock(): Boolean {
        val until = deadline ?: return false
        if (now() > until) {
            deadline = null
            return true
        }
        return false
    }
}
