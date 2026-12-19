package dev.nazatric.kubedroid.agent

/** Small boundary for safe diagnostic events; lower modules never depend on Android storage. */
fun interface DiagnosticLogSink {
    fun event(category: String, eventName: String, details: String)

    fun critical(category: String, eventName: String, details: String) =
        event(category, "ERROR: $eventName", details)
}
