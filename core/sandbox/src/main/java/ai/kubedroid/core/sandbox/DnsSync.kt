package ai.kubedroid.core.sandbox

import java.io.File

/**
 * Device DNS sync — Android owns name resolution: the guest resolver
 * comes from the device's active network (ConnectivityManager) instead
 * of the old hard-coded 8.8.8.8/1.1.1.1 guesses, refreshed on every
 * network change. Pure file logic (JVM-testable); the app pushes the
 * live list through [write] and [SandboxCommand.dnsServers].
 */
object DnsSync {

    /** Used when the device reports nothing usable. */
    val FALLBACK: List<String> = listOf("8.8.8.8", "1.1.1.1")

    private const val MAX_SERVERS = 4

    /** Valid, deduped, capped nameserver list — [FALLBACK] when empty. */
    fun normalize(servers: Collection<String>): List<String> {
        val seen = LinkedHashSet<String>()
        for (raw in servers) {
            val s = raw.trim()
            if (s.isNotEmpty() && isIpAddress(s)) {
                seen.add(s)
                if (seen.size >= MAX_SERVERS) break
            }
        }
        return if (seen.isEmpty()) FALLBACK else seen.toList()
    }

    /** IPv4 dotted quad or a plausible IPv6 literal. */
    internal fun isIpAddress(s: String): Boolean {
        val v4 = s.split('.')
        if (v4.size == 4 && v4.all { p ->
                p.isNotEmpty() && p.length <= 3 && p.all { it in '0'..'9' } && p.toInt() <= 255
            }
        ) {
            return true
        }
        return s.contains(':') &&
            s.length >= 3 &&
            s.all { it in "0123456789abcdefABCDEF:." }
    }

    /** Classic resolv.conf body. */
    fun resolvConf(servers: List<String>): String =
        servers.joinToString(separator = "") { "nameserver $it\n" }

    /**
     * Write the resolver everywhere the engines read it:
     *  - `root/etc/resolv.conf`  — PRoot's bind source
     *    (`-b …:/etc/resolv.conf`);
     *  - `rootfs/etc/resolv.conf` — shroot's guest `/etc/resolv.conf`.
     * Returns the normalized list actually written.
     */
    fun write(paths: SandboxPaths, servers: Collection<String>): List<String> {
        val list = normalize(servers)
        val text = resolvConf(list)
        val targets = listOf(
            File(paths.root, "etc/resolv.conf"),
            File(paths.rootfs, "etc/resolv.conf"),
        )
        for (file in targets) {
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(text)
            }
        }
        return list
    }
}
