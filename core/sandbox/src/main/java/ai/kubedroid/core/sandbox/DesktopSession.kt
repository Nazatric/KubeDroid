package ai.kubedroid.core.sandbox

/**
 * Pure builder for the graphical session started on DISPLAY :1 after
 * Xvfb is up (device report item 3): openbox + tint2 taskbar +
 * pcmanfm desktop + a terminal + feh wallpaper, wrapped in a dbus
 * session when dbus-run-session exists (plain sh otherwise). One
 * tracked shell process — spawn-name tracking and [SandboxSupervisor
 * .desktopAlive] stay exactly as they were.
 */
object DesktopSession {

    /** Desktop geometry shared with Xvfb (kept by SandboxSupervisor). */
    const val GEOMETRY = "1280x720x24"

    /**
     * 1x1 dark PNG (#14161B, CRC-verified) the guest writes for feh
     * to fill the desktop with.
     */
    private const val BG_SCRIPT =
        "python3 -c \"open('/root/.kd_bg.png','wb').write(" +
            "bytes.fromhex('89504e470d0a1a0a0000000d4948445200000001" +
            "0000000108060000001f15c4890000000d4944415478da63101193" +
            "fe0f0001cc01451a14d7210000000049454e44ae426082'))\" " +
            ">/dev/null 2>&1 || true"

    /**
     * The shell body run on DISPLAY :1. Tokens are asserted by
     * [DesktopSessionTest] — this is the gate for "a real Linux
     * desktop actually starts".
     */
    fun script(): String = """
        DISPLAY=:1
        export DISPLAY
        $BG_SCRIPT
        openbox &
        tint2 &
        pcmanfm --desktop &
        lxterminal &
        feh --bg-fill /root/.kd_bg.png 2>/dev/null &
        wait
    """.trimIndent()

    /**
     * `dbus-run-session -- sh -c '<script>'` with a plain-sh fallback
     * when dbus-x11 is not installed yet (offline first boot).
     */
    fun command(): List<String> = listOf(
        "sh",
        "-c",
        "if command -v dbus-run-session >/dev/null 2>&1; then " +
            "exec dbus-run-session -- sh -c " + shellQuote(script()) + "; " +
            "else exec sh -c " + shellQuote(script()) + "; fi",
    )

    /** Single-quote for the POSIX shell (the script contains none). */
    internal fun shellQuote(text: String): String = "'" + text.replace("'", "'\\''") + "'"

    /** apt packages the session needs on top of CORE_PACKAGES. */
    val APT_PACKAGES = listOf(
        "tint2", "pcmanfm", "lxterminal", "feh", "dbus-x11",
        "fonts-dejavu-core", "wmctrl", "xclip",
    )

    /**
     * On-demand install used by startDesktop when the rootfs predates
     * the desktop package set (upgrades) — a no-op when everything is
     * present, best-effort when offline.
     */
    fun aptScript(): String =
        "command -v tint2 >/dev/null 2>&1 && command -v pcmanfm >/dev/null 2>&1 || " +
            "(apt-get update -qq >/dev/null 2>&1; " +
            "apt-get install -y -qq ${APT_PACKAGES.joinToString(" ")} >/dev/null 2>&1) || true"
}
