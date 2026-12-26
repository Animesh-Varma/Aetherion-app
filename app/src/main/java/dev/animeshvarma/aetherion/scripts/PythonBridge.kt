package dev.animeshvarma.aetherion.scripts

/**
 * Boundary interfaces called from Python via Chaquopy.
 * Kept as Kotlin `fun interface` so each compiles to a single-abstract-method
 * Java interface, which Chaquopy exposes to Python as an ordinary Java object.
 */
fun interface PythonTransportBridge {
    /** Receive a JSON action envelope and return a JSON response envelope. */
    fun send(requestJson: String): String
}

fun interface PythonLogBridge {
    fun log(message: String)
}
