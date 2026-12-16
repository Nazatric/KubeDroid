package dev.nazatric.kubedroid.core.terminal

enum class TerminalSessionState {
    Idle,
    Starting,
    Ready,
    Stopped,
    Failed,
}

enum class TerminalKeyAction {
    Enter,
    Tab,
    Escape,
    Control,
    ArrowUp,
    ArrowDown,
}
