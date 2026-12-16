package dev.nazatric.kubedroid.core.terminal

enum class TerminalSessionState { NotStarted, Starting, Ready, Stopped, Failed }

enum class TerminalKeyAction { Enter, Tab, Escape, Interrupt, Left, Right, Up, Down }
