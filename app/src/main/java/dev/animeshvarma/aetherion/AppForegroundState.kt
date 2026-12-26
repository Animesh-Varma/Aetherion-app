package dev.animeshvarma.aetherion

import java.util.concurrent.atomic.AtomicBoolean

/** Process-wide foreground flag updated by [AetherionApplication] activity callbacks. */
class AppForegroundState(initial: Boolean = false) {
    private val foreground = AtomicBoolean(initial)

    fun isForeground(): Boolean = foreground.get()

    fun setForeground(value: Boolean) {
        foreground.set(value)
    }
}
