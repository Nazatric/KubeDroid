package dev.nazatric.kubedroid.core.runtime

interface RuntimeEngine {
    val status: RuntimeStatus
}

enum class RuntimeStatus {
    NotConfigured,
    Starting,
    Ready,
    Stopped,
    Failed,
}
