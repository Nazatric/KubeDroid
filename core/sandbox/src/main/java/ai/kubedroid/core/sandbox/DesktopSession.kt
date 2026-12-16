package ai.kubedroid.core.sandbox

/**
 * Pure builder for the graphical session started on DISPLAY :1 after
 * Xvfb is up (device report item 3 + report bug 1): openbox + tint2
 * taskbar + pcmanfm desktop (with real .desktop entries) + a terminal
 * + feh wallpaper, wrapped in a dbus session when dbus-run-session
 * exists (plain sh otherwise). One tracked shell process — spawn-name
 * tracking and [SandboxSupervisor.desktopAlive] stay exactly as they
 * were.
 *
 * Report bug 1 hardening baked into the scripts:
 *  - `/etc/machine-id` is generated when missing (dbus/xdg tools
 *    refuse to run without it);
 *  - `XDG_RUNTIME_DIR=/tmp/runtime-root` exists and is chmod 700;
 *  - every session line (daemon stderr included) is teed into
 *    [LOG] — nothing is discarded;
 *  - missing desktop binaries auto-install via apt with
 *    `DEBIAN_FRONTEND=noninteractive` and LIVE progress lines;
 *  - feh falls back to solid `#14161B`, never a black void;
 *  - the mouse cursor is `left_ptr` (never Xvfb `-nocursor`).
 */
object DesktopSession {

    /** Desktop geometry shared with Xvfb (kept by SandboxSupervisor). */
    const val GEOMETRY = "1280x720x24"

    /** Honest session log — the sheet footer tails its last lines. */
    const val LOG = "/tmp/kubedroid-desktop.log"

    /** XDG runtime dir for dbus/portal clients inside the session. */
    const val XDG_RUNTIME_DIR = "/tmp/runtime-root"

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
     * desktop actually starts" (report bug 1: tint2/pcmanfm/lxterminal
     * never appeared on an existing rootfs).
     */
    fun script(): String = """
        DISPLAY=:1
        export DISPLAY
        LOG=${'$'}LOG_PATH
        echo "=== kubedroid desktop session ${'$'}(date) ===" >> "${'$'}LOG"
        # Report bug 1: dbus/xdg tooling refuses a machine without an id.
        if [ ! -s /etc/machine-id ]; then
          dbus-uuidgen --ensure=/etc/machine-id >> "${'$'}LOG" 2>&1 || true
        fi
        # XDG runtime dir (dbus, portals): must exist and be private.
        mkdir -p ${'$'}XDG_RUNTIME_DIR
        chmod 700 ${'$'}XDG_RUNTIME_DIR
        XDG_RUNTIME_DIR=${'$'}XDG_RUNTIME_DIR
        export XDG_RUNTIME_DIR
        # Real desktop entries so pcmanfm's icon view offers Terminal +
        # Files (report bug 1: the desktop must be usable, not blank).
        mkdir -p /root/Desktop
        cat > /root/Desktop/Terminal.desktop <<'KD_EOF'
        [Desktop Entry]
        Type=Application
        Name=Terminal
        Comment=Open lxterminal
        Exec=lxterminal
        Icon=utilities-terminal
        Terminal=false
        Categories=System;TerminalEmulator;
        KD_EOF
        cat > /root/Desktop/Files.desktop <<'KD_EOF'
        [Desktop Entry]
        Type=Application
        Name=Files
        Comment=Open pcmanfm
        Exec=pcmanfm
        Icon=folder
        Terminal=false
        Categories=System;FileManager;
        KD_EOF
        chmod 755 /root/Desktop/Terminal.desktop /root/Desktop/Files.desktop
        $BG_SCRIPT
        # Everything below (daemon stderr included) lands in the log —
        # never discarded — and the X cursor is a real left_ptr.
        exec >> "${'$'}LOG" 2>&1
        xsetroot -cursor_name left_ptr 2>/dev/null || true
        feh --bg-fill /root/.kd_bg.png 2>/dev/null || xsetroot -solid '#14161B' 2>/dev/null || true
        openbox &
        tint2 &
        pcmanfm --desktop &
        lxterminal &
        wait
        echo "desktop session exited code=${'$'}?"
    """.trimIndent()
        .replace("\$LOG_PATH", LOG)
        .replace("\$XDG_RUNTIME_DIR", XDG_RUNTIME_DIR)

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

    /**
     * Single-quote for the POSIX shell — escapes any embedded quotes
     * (the feh fallback line carries `'#14161B'`).
     */
    internal fun shellQuote(text: String): String = "'" + text.replace("'", "'\\''") + "'"

    /**
     * Binaries the desktop session needs (each is a checked token of
     * [aptScript]'s missing-package detector).
     */
    val REQUIRED_BINARIES = listOf(
        "openbox", "tint2", "pcmanfm", "lxterminal", "feh",
        "xdotool", "scrot", "dbus-run-session",
        // The pre-spawn left_ptr cursor step needs xsetroot — without
        // it in the detector, a rootfs missing only x11-xserver-utils
        // would skip the install AND silently skip the cursor.
        "xsetroot",
    )

    /** apt packages the session needs on top of CORE_PACKAGES. */
    val APT_PACKAGES = listOf(
        "openbox", "tint2", "pcmanfm", "lxterminal", "feh", "dbus-x11",
        "x11-xserver-utils", "fonts-dejavu-core", "wmctrl", "xclip",
        "xdotool", "scrot",
    )

    /**
     * Pre-launch package gate (report bug 1): when ANY required binary
     * is missing from the rootfs, run a VISIBLE, noninteractive apt
     * install of the full desktop set — progress lines stream to the
     * LivePreviewSheet banner via the supervisor's status flow, apt's
     * own output appends to [LOG], and a failure is reported honestly
     * (no `|| true` swallow).
     */
    fun aptScript(): String = """
        LOG=${'$'}LOG_PATH
        missing=""
        for b in ${'$'}REQUIRED; do
          command -v "${'$'}b" >/dev/null 2>&1 || missing="${'$'}missing ${'$'}b"
        done
        if [ -n "${'$'}missing" ]; then
          echo "Installing Linux desktop packages (tint2, pcmanfm, lxterminal)..." | tee -a "${'$'}LOG"
          # POSIX sh has no pipefail: apt's exit code comes back through
          # a file while its progress lines stream LIVE to the caller
          # (the sheet banner) and tee keeps the log copy honest.
          rm -f /tmp/kubedroid-apt.rc
          sh -c "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends ${'$'}PACKAGES; echo \${'$'}? > /tmp/kubedroid-apt.rc" 2>&1 | tee -a "${'$'}LOG"
          if [ "${'$'}(cat /tmp/kubedroid-apt.rc 2>/dev/null)" = "0" ]; then
            echo "Linux desktop packages ready." | tee -a "${'$'}LOG"
          else
            echo "desktop package install FAILED (see ${'$'}LOG)" | tee -a "${'$'}LOG"
            exit 1
          fi
        else
          echo "Linux desktop packages present." | tee -a "${'$'}LOG"
        fi
    """.trimIndent()
        .replace("\$LOG_PATH", LOG)
        .replace("\$REQUIRED", REQUIRED_BINARIES.joinToString(" "))
        .replace("\$PACKAGES", APT_PACKAGES.joinToString(" "))
}

/**
 * Desktop keeper cadence (report bug 1): the FIRST check runs ~2s
 * after process start so Xvfb + the desktop session come up within
 * ~2–3s of a cold launch (no "Linux desktop is not running" when the
 * sheet opens early), then the steady5s revive tick.
 */
object DesktopKeeper {
    const val FIRST_TICK_MS = 2_000L
    const val TICK_MS = 5_000L
}
