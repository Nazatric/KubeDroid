package ai.kubedroid.core.terminal

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device P0 gate — `BadForegroundServiceNotificationException
 * (id=4401)`: SystemUI refuses notification small icons that are
 * `<adaptive-icon>` (mipmaps) or otherwise invalid, and the rejection
 * CRASHES the app ("Couldn't create icon"). Every `setSmallIcon(...)`
 * call site in the repo must therefore reference a plain `<vector>`
 * drawable under `res/drawable/` — never a mipmap, never an
 * adaptive-icon.
 */
class NotificationIconTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("repo root (settings.gradle.kts) not found above ${System.getProperty("user.dir")}")
    }

    /** Every PRODUCTION `.kt` source (src/main only — test files talk
     *  about setSmallIcon too and would false-match). */
    private fun kotlinSources(root: File): Sequence<File> {
        val moduleRoots = listOf(
            File(root, "app/src"),
            File(root, "core"),
            File(root, "feature"),
        )
        return moduleRoots.asSequence()
            .filter { it.isDirectory }
            .flatMap { base -> base.walkTopDown() }
            .filter {
                it.isFile &&
                    it.extension == "kt" &&
                    it.path.replace(File.separatorChar, '/').contains("/src/main/")
            }
    }

    /** Content with `<?xml?>` and leading comments removed. */
    private fun vectorBody(file: File): String {
        var text = file.readText()
        text = text.substringAfter("?>", text)
        text = text.trimStart()
        while (text.startsWith("<!--")) {
            text = text.substringAfter("-->", "").trimStart()
        }
        return text
    }

    private fun drawableFile(root: File, name: String): File? =
        listOf(File(root, "app/src"), File(root, "core"), File(root, "feature"))
            .asSequence()
            .filter { it.isDirectory }
            .flatMap { base -> base.walkTopDown() }
            .firstOrNull {
                it.isFile &&
                    it.name == "$name.xml" &&
                    it.path.replace(File.separatorChar, '/').contains("/res/drawable")
            }

    @Test
    fun everySetSmallIconReferencesAPlainVectorDrawable() {
        val root = repoRoot()
        val callSites = kotlinSources(root)
            .filter { "setSmallIcon(" in it.readText() }
            .toList()
        assertTrue(
            "expected at least the two foreground-service notifications",
            callSites.size >= 2,
        )
        for (site in callSites) {
            val text = site.readText()
            val refs = Regex("""setSmallIcon\(\s*([A-Za-z0-9_.]+)""").findAll(text)
                .map { it.groupValues[1] }
                .toList()
            assertTrue("${site.name}: setSmallIcon without a resource ref", refs.isNotEmpty())
            for (ref in refs) {
                val resName = ref.substringAfterLast('.')
                assertTrue(
                    "${site.path}: setSmallIcon must reference a drawable resource, got '$ref'",
                    resName.isNotEmpty() && resName != ref,
                )
                val file = drawableFile(root, resName)
                    ?: error("${site.path}: drawable $resName.xml not found under any res/drawable")
                val content = vectorBody(file)
                assertTrue(
                    "${file.path}: notification icon must be a plain <vector>, got " +
                        content.take(40),
                    content.startsWith("<vector"),
                )
                assertFalse(
                    "${file.path}: <adaptive-icon> is rejected by SystemUI",
                    "adaptive-icon" in content,
                )
                assertFalse(
                    "${file.path}: notification icons must live in res/drawable, not mipmap",
                    file.path.replace(File.separatorChar, '/').contains("/mipmap"),
                )
            }
        }
    }

    @Test
    fun statIconIsADedicated24dpMonochromeVector() {
        val root = repoRoot()
        val file = drawableFile(root, "ic_stat_kubedroid")
            ?: error("ic_stat_kubedroid.xml missing")
        val body = file.readText()
        val content = vectorBody(file)
        assertTrue(content.startsWith("<vector"))
        assertFalse("adaptive-icon" in content)
        assertTrue("viewportWidth=24 missing", "android:viewportWidth=\"24\"" in body)
        assertTrue("viewportHeight=24 missing", "android:viewportHeight=\"24\"" in body)
        // Monochrome: every fillColor is solid white (SystemUI tints it).
        val fills = Regex("""android:fillColor="(#[0-9A-Fa-f]{8})"""").findAll(body)
            .map { it.groupValues[1] }
            .toList()
        assertTrue("no fillColor paths found", fills.isNotEmpty())
        assertTrue(
            "notification icon must be white (system tints the alpha mask): $fills",
            fills.all { it.equals("#FFFFFFFF", ignoreCase = true) },
        )
    }
}
