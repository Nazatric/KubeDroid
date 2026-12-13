package ai.kubedroid.core.design

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * P2 gate: real official brand VectorDrawables in `res/drawable/` —
 * converted by `scripts/svg2vd.py` from OFFICIAL marks only
 * (@lobehub/icons MIT + anomalyco/opencode MIT, fetched by
 * `scripts/fetch_brand_svgs.py`). Zero hand-drawn SVGs, zero emoji.
 *
 * These tests fail if a brand file is missing, empty, or degenerates
 * into a fake placeholder (the wordmark must carry the real 16-path
 * 234x42 geometry from the opencode repo).
 */
class BrandDrawableTest {

    private val expected = listOf(
        "brand_opencode.xml",
        "brand_opencode_wordmark.xml",
        "brand_anthropic.xml",
        "brand_claude.xml",
        "brand_gemini.xml",
        "brand_deepseek.xml",
        "brand_openai.xml",
        "brand_openrouter.xml",
        "brand_github.xml",
        "brand_antigravity.xml",
        "brand_google.xml",
    )

    private fun drawable(name: String): File {
        val candidates = listOf(
            File("src/main/res/drawable", name),
            File("core/design/src/main/res/drawable", name),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("missing brand drawable: $name (looked in ${candidates.map { it.path }})")
    }

    private fun parse(file: File): Pair<Element, List<Element>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val vector = doc.documentElement
        val paths = buildList {
            val nodes = vector.getElementsByTagName("path")
            for (i in 0 until nodes.length) add(nodes.item(i) as Element)
        }
        return vector to paths
    }

    @Test
    fun `every official brand drawable exists as a real vector with path data`() {
        for (name in expected) {
            val file = drawable(name)
            val (vector, paths) = parse(file)
            assertEquals("$name must be a <vector>", "vector", vector.tagName)
            val vw = vector.getAttribute("android:viewportWidth").toFloat()
            val vh = vector.getAttribute("android:viewportHeight").toFloat()
            assertTrue("$name viewport must be positive", vw > 0f && vh > 0f)
            assertTrue("$name must ship at least one path", paths.isNotEmpty())
            for (path in paths) {
                val data = path.getAttribute("android:pathData")
                assertTrue("$name pathData must not be empty", data.isNotBlank())
                assertTrue(
                    "$name path must carry a fillColor",
                    path.getAttribute("android:fillColor").startsWith("#"),
                )
            }
        }
    }

    @Test
    fun `opencode wordmark carries the official 234x42 geometry`() {
        val (vector, paths) = parse(drawable("brand_opencode_wordmark.xml"))
        assertEquals("234", vector.getAttribute("android:viewportWidth"))
        assertEquals("42", vector.getAttribute("android:viewportHeight"))
        assertTrue(
            "the real geometric wordmark has 16 paths — a fake glyph would be 1-2",
            paths.size >= 10,
        )
    }

    @Test
    fun `brand marks are tintable monochrome except the two tone wordmark`() {
        // The lobehub Mono marks convert to tintable black fills.
        for (name in listOf("brand_openai.xml", "brand_gemini.xml", "brand_github.xml")) {
            val (_, paths) = parse(drawable(name))
            for (path in paths) {
                assertEquals(
                    "$name must be tintable black (use android:tint at the call site)",
                    "#FF000000",
                    path.getAttribute("android:fillColor"),
                )
            }
        }
    }
}
