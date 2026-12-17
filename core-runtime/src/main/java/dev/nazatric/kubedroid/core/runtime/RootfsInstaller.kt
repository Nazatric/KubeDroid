package dev.nazatric.kubedroid.core.runtime

import android.content.Context
import android.system.Os
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

sealed interface RootfsInstallProgress {
    data object IDLE : RootfsInstallProgress
    data object FETCHING_MANIFEST : RootfsInstallProgress
    data class DOWNLOADING(val bytesRead: Long, val totalBytes: Long) : RootfsInstallProgress
    data object VERIFYING : RootfsInstallProgress
    data class EXTRACTING(val filesExtracted: Int) : RootfsInstallProgress
    data object CONFIGURING : RootfsInstallProgress
    data class READY(val distro: LinuxDistro) : RootfsInstallProgress
    data class FAILED(val userMessage: String) : RootfsInstallProgress
}

@Serializable
data class InstalledLinuxDistro(val distro: String, val rootfsDirectory: String, val installedAtMillis: Long)

/** Downloads only official manifests and archives, verifies bytes, then commits a complete rootfs. */
class RootfsInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val filesDir = appContext.filesDir
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val mutableProgress = MutableStateFlow<RootfsInstallProgress>(RootfsInstallProgress.IDLE)
    val progress: StateFlow<RootfsInstallProgress> = mutableProgress.asStateFlow()

    suspend fun install(distro: LinuxDistro) = withContext(Dispatchers.IO) {
        val linuxDirectory = File(filesDir, LINUX_DIRECTORY).apply { mkdirs() }
        val cache = File(appContext.cacheDir, "rootfs-${distro.name.lowercase()}-download.tar.gz.part")
        val staging = File(linuxDirectory, "${distro.name.lowercase()}.staging")
        try {
            mutableProgress.value = RootfsInstallProgress.FETCHING_MANIFEST
            val release = when (distro) {
                LinuxDistro.UBUNTU -> LinuxDistroCatalog.resolveUbuntu(
                    readHttps(URL(LinuxDistroCatalog.UBUNTU_RELEASES + "SHA256SUMS")),
                )
                LinuxDistro.ALPINE -> LinuxDistroCatalog.resolveAlpine(readHttps(URL(LinuxDistroCatalog.ALPINE_LATEST)))
            }
            download(release.downloadUrl, cache)
            mutableProgress.value = RootfsInstallProgress.VERIFYING
            val actual = cache.inputStream().buffered().use { ChecksumVerifier.sha256(it) }
            check(actual.equals(release.sha256, ignoreCase = true)) {
                cache.delete()
                "The downloaded file did not pass its safety check."
            }
            deleteTree(staging)
            staging.mkdirs()
            mutableProgress.value = RootfsInstallProgress.EXTRACTING(0)
            SafeTarExtractor.extract(cache, staging) { count ->
                mutableProgress.value = RootfsInstallProgress.EXTRACTING(count)
            }
            currentCoroutineContext().ensureActive()
            mutableProgress.value = RootfsInstallProgress.CONFIGURING
            configureRootfs(staging, distro)
            installShrootIfAvailable(cache, release.sha256, linuxDirectory, distro)
            commitRootfs(linuxDirectory, staging, distro)
            saveMetadata(linuxDirectory, distro)
            cache.delete()
            mutableProgress.value = RootfsInstallProgress.READY(distro)
        } catch (cancelled: CancellationException) {
            deleteTree(staging)
            throw cancelled
        } catch (_: Throwable) {
            deleteTree(staging)
            mutableProgress.value = RootfsInstallProgress.FAILED("Setup failed. Try again.")
        }
    }

    fun installedDistro(): LinuxDistro? {
        val file = File(File(filesDir, LINUX_DIRECTORY), METADATA_FILE)
        val installed = runCatching { json.decodeFromString<InstalledLinuxDistro>(file.readText()) }.getOrNull() ?: return null
        val distro = LinuxDistro.entries.firstOrNull { it.name == installed.distro } ?: return null
        return distro.takeIf { File(installed.rootfsDirectory).isDirectory }
    }

    fun reset() {
        val linuxDirectory = File(filesDir, LINUX_DIRECTORY)
        LinuxDistro.entries.forEach { distro ->
            deleteTree(File(linuxDirectory, distro.name.lowercase()))
            deleteTree(File(linuxDirectory, "${distro.name.lowercase()}.staging"))
            deleteTree(File(linuxDirectory, "${distro.name.lowercase()}.previous"))
        }
        deleteTree(File(linuxDirectory, "shroot-library"))
        LinuxDistro.entries.forEach { distro ->
            File(appContext.cacheDir, "rootfs-${distro.name.lowercase()}-download.tar.gz.part").delete()
        }
        File(linuxDirectory, METADATA_FILE).delete()
        mutableProgress.value = RootfsInstallProgress.IDLE
    }

    private suspend fun readHttps(url: URL): String = withContext(Dispatchers.IO) {
        val connection = openHttps(url)
        try { connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } }
        finally { connection.disconnect() }
    }

    private suspend fun download(url: URL, destination: File) = withContext(Dispatchers.IO) {
        require(url.protocol == "https") { "Downloads must use HTTPS" }
        destination.parentFile?.mkdirs()
        val existingLength = destination.length()
        var connection = openHttps(url, existingLength)
        val resumedRangeMatches = connection.getHeaderField("Content-Range")?.startsWith("bytes $existingLength-") == true
        if (existingLength > 0 && (connection.responseCode != HttpURLConnection.HTTP_PARTIAL || !resumedRangeMatches)) {
            connection.disconnect()
            destination.delete()
            connection = openHttps(url, 0)
        }
        try {
            check(connection.responseCode in 200..299) { "Download is not available" }
            val offset = if (connection.responseCode == HttpURLConnection.HTTP_PARTIAL) existingLength else 0L
            val total = connection.contentLengthLong.takeIf { it > 0 }?.plus(offset) ?: 0L
            var read = offset
            connection.inputStream.use { input ->
                FileOutputStream(destination, offset > 0).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        read += count
                        mutableProgress.value = RootfsInstallProgress.DOWNLOADING(read, total)
                    }
                    output.fd.sync()
                }
            }
            check(destination.length() > 0) { "Download is empty" }
        } finally {
            connection.disconnect()
        }
    }

    private fun openHttps(url: URL, rangeStart: Long = 0): HttpURLConnection {
        require(url.protocol == "https") { "Downloads must use HTTPS" }
        return (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = NETWORK_TIMEOUT_MS
            readTimeout = NETWORK_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "KubeDroid/0.4")
            if (rangeStart > 0) setRequestProperty("Range", "bytes=$rangeStart-")
            connect()
            check(this.url.protocol == "https") { "Downloads must stay on HTTPS" }
        }
    }

    private fun configureRootfs(root: File, distro: LinuxDistro) {
        val etc = File(root, "etc")
        val profileDir = File(etc, "profile.d")
        val tmp = File(root, "tmp")
        listOf(etc, profileDir, File(root, "workspace"), tmp, File(root, "usr/local/bin")).forEach { it.mkdirs() }
        File(etc, "resolv.conf").writeText(RESOLVER_TEXT)
        File(etc, "hosts").writeText("127.0.0.1 localhost\n")
        tmp.setReadable(true, false)
        tmp.setWritable(true, false)
        tmp.setExecutable(true, false)
        File(profileDir, "kubedroid.sh").writeText(PROFILE_TEXT)
        writeSetupTools(root, distro)
    }

    private suspend fun installShrootIfAvailable(archive: File, checksum: String, linuxDirectory: File, distro: LinuxDistro) {
        val kernel = LinuxEngineDetector.parseKernelVersion(Os.uname().release) ?: return
        if (kernel.first < 5 || kernel.first == 5 && kernel.second < 15) return
        val nativeDirectory = File(appContext.applicationInfo.nativeLibraryDir)
        if (LinuxEngineDetector.detect(Os.uname().release, nativeDirectory) != LinuxEngineType.SHROOT) return
        val cli = File(nativeDirectory, SHROOT_CLI)
        val library = File(linuxDirectory, "shroot-library")
        library.mkdirs()
        val base = listOf(cli.absolutePath, "--runtime", nativeDirectory.absolutePath, "--library", library.absolutePath)
        if (library.exists()) runShroot(base + listOf("remove", distro.name.lowercase()), required = false)
        runShroot(
            base + listOf(
                "install", archive.absolutePath, "--rootfs", "--sha256", checksum,
                "--name", distro.name.lowercase(), "--replace-resolver", RESOLVER_TEXT.trimEnd(),
            ),
        )
        runShroot(
            base + listOf(
                "exec", distro.name.lowercase(), "--", "/bin/sh", "-c",
                shrootSetupCommand(distro),
            ),
        )
    }

    private suspend fun runShroot(arguments: List<String>, required: Boolean = true) {
        val log = File(appContext.cacheDir, "shroot-command.log")
        val process = ProcessBuilder(arguments).apply {
            environment()["LD_LIBRARY_PATH"] = File(appContext.applicationInfo.nativeLibraryDir).absolutePath
        }.redirectErrorStream(true).redirectOutput(log).start()
        try {
            while (!process.waitFor(250, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                currentCoroutineContext().ensureActive()
            }
            if (required && process.exitValue() != 0) error("Linux setup could not finish")
        } catch (cancelled: CancellationException) {
            process.destroy()
            if (!process.waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)) process.destroyForcibly()
            throw cancelled
        } finally {
            log.delete()
        }
    }

    private fun writeSetupTools(root: File, distro: LinuxDistro) {
        val setup = File(root, "usr/local/bin/kubedroid-setup-tools")
        setup.writeText("#!/bin/sh\nset -e\n${setupToolsCommand(distro)}\n")
        setup.setExecutable(true, false)
    }

    private fun setupToolsCommand(distro: LinuxDistro): String = when (distro) {
        LinuxDistro.UBUNTU -> """export DEBIAN_FRONTEND=noninteractive
mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial
for attempt in 1 2 3; do
  apt-get -o Acquire::Retries=2 update && break
  [ "${'$'}attempt" -lt 3 ] || exit 1
  sleep ${'$'}((attempt * 2))
done
dpkg --configure -a || true
apt-get -o Dpkg::Options::=--force-confnew -o Acquire::Retries=2 install -y --no-install-recommends git curl ca-certificates nodejs npm python3
command -v git >/dev/null && command -v curl >/dev/null && command -v python3 >/dev/null"""
        LinuxDistro.ALPINE -> "apk update && apk add --no-cache git curl ca-certificates nodejs npm python3 && command -v git && command -v curl && command -v python3"
    }

    private fun shrootSetupCommand(distro: LinuxDistro): String {
        val profile = listOf(
            "export HOME=/workspace",
            "export TERM=xterm-256color",
            "export PS1='~/workspace $ '",
            "cd /workspace",
        ).joinToString(" ") { shellQuote(it) }
        val tools = "#!/bin/sh\nset -e\n${setupToolsCommand(distro)}\n"
        return listOf(
            "mkdir -p /workspace /tmp /etc/profile.d /usr/local/bin",
            "chmod 1777 /tmp",
            "printf '%s\\n' 'nameserver 1.1.1.1' 'nameserver 8.8.8.8' > /etc/resolv.conf",
            "printf '%s\\n' '127.0.0.1 localhost' > /etc/hosts",
            "printf '%s\\n' $profile > /etc/profile.d/kubedroid.sh",
            "printf '%s' ${shellQuote(tools)} > /usr/local/bin/kubedroid-setup-tools",
            "chmod +x /usr/local/bin/kubedroid-setup-tools",
        ).joinToString("; ")
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun commitRootfs(linuxDirectory: File, staging: File, distro: LinuxDistro) {
        val target = File(linuxDirectory, distro.name.lowercase())
        val backup = File(linuxDirectory, "${distro.name.lowercase()}.previous")
        deleteTree(backup)
        if (target.exists()) Files.move(target.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
        try {
            Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            deleteTree(backup)
        } catch (failure: Throwable) {
            if (!target.exists() && backup.exists()) Files.move(backup.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            throw failure
        }
    }

    private fun saveMetadata(directory: File, distro: LinuxDistro) {
        val target = File(directory, METADATA_FILE)
        val temporary = File(directory, "$METADATA_FILE.tmp")
        val data = InstalledLinuxDistro(distro.name, File(directory, distro.name.lowercase()).absolutePath, System.currentTimeMillis())
        FileOutputStream(temporary).use { output ->
            output.write(json.encodeToString(InstalledLinuxDistro.serializer(), data).toByteArray())
            output.fd.sync()
        }
        try { Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (_: Exception) { Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun deleteTree(file: File) {
        if (!file.exists() && !Files.isSymbolicLink(file.toPath())) return
        if (Files.isSymbolicLink(file.toPath()) || file.isFile) file.delete()
        else file.listFiles()?.forEach(::deleteTree).also { file.delete() }
    }

    companion object {
        const val LINUX_DIRECTORY = "linux"
        const val METADATA_FILE = "installed.json"
        private const val SHROOT_CLI = "libshroot_cli.so"
        private const val NETWORK_TIMEOUT_MS = 20_000
        private const val RESOLVER_TEXT = "nameserver 1.1.1.1\nnameserver 8.8.8.8\n"
        private const val PROFILE_TEXT = "export HOME=/workspace\nexport TERM=xterm-256color\nexport PS1='~/workspace $ '\ncd /workspace\n"

    }
}
