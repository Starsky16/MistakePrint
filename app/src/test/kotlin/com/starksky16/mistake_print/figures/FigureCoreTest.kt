package com.starksky16.mistake_print.figures

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** 对齐 Dart 版 function_spec / figure_spec / figure_store / svg_bounds 的验收。 */
class FigureCoreTest {
    private fun tmpDir(): File = File(System.getProperty("java.io.tmpdir"), "mp-fig-${System.nanoTime()}").apply { mkdirs() }

    @Test
    fun buildFunctionFigure校验范围与表达式() {
        val fig = buildFunctionFigure(listOf("x^2-2"))
        assertEquals(listOf("x^2-2"), fig.expressions)
        assertEquals(-6.0, fig.xMin, 1e-9)
        assertEquals(6.0, fig.xMax, 1e-9)
        assertEquals("y=x^2-2", fig.label)

        assertThrows(IllegalArgumentException::class.java) { buildFunctionFigure(listOf("x"), xMin = 6.0, xMax = 6.0) }
        assertThrows(IllegalArgumentException::class.java) { buildFunctionFigure(listOf("x"), yMin = 6.0, yMax = 3.0) }
        assertThrows(IllegalArgumentException::class.java) { buildFunctionFigure(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { buildFunctionFigure(List(5) { "x" }) }
        assertThrows(IllegalArgumentException::class.java) { buildFunctionFigure(listOf("ln(x)"), xMin = -6.0, xMax = 0.0) }
    }

    @Test
    fun niceStep与tickLabel() {
        assertEquals(5.0, niceStep(12.0, 5), 1e-9)
        assertEquals(10.0, niceStep(12.0, 2), 1e-9)
        assertEquals(2.0, niceStep(12.0, 6), 1e-9)
        assertEquals(1.0, niceStep(0.0, 3), 1e-9)
        assertEquals("0", tickLabel(-0.0))
        assertEquals("2.5", tickLabel(2.5))
    }

    @Test
    fun figureSpec序列化往返() {
        val specs: List<FigureSpec> = listOf(
            FunctionSpec(FunctionFigure(listOf("x"), -6.0, 6.0, -6.0, 6.0)),
            RasterSpec("fig2.png", 384, 120),
            SvgSpec("<svg viewBox=\"0 0 300 200\"></svg>", 300, 200),
        )
        for (spec in specs) {
            val raw = spec.toJson()
            val restored = FigureSpec.fromJson(spec.kind, raw)
            assertEquals(spec, restored)
        }
        assertNull(FigureSpec.fromJson("unknown", JSONObject()))
        assertNull(FigureSpec.fromJson("svg", JSONObject()))
        assertNull(FigureSpec.fromJson("raster", JSONObject()))
    }

    @Test
    fun svg字体兜底与viewBox读取() {
        val s = "<svg viewBox=\"10 20 300 200\"><text x=\"1\" y=\"2\">A</text><text x=\"3\" y=\"4\" font-family=\"serif\">B</text></svg>"
        val fixed = ensureSvgFontFamily(s)
        assertTrue(fixed.contains("font-family=\"NotoSansSC\""))
        assertFalse(fixed.contains("font-family=\"serif\" font-family"))
        val rect = svgViewBoxRect(s)
        assertArrayEquals(doubleArrayOf(10.0, 20.0, 300.0, 200.0), rect, 1e-9)
        assertEquals(300 to 200, svgViewBoxSize(s))
    }

    @Test
    fun normalizeSvgViewBox只扩不缩() {
        val normal = "<svg viewBox=\"0 0 100 100\"><line x1=\"10\" y1=\"10\" x2=\"50\" y2=\"50\"/></svg>"
        assertEquals(normal, normalizeSvgViewBox(normal))

        val overflow = "<svg viewBox=\"0 0 100 100\"><line x1=\"10\" y1=\"10\" x2=\"300\" y2=\"300\"/></svg>"
        val fixed = normalizeSvgViewBox(overflow)
        assertNotEquals(overflow, fixed)
        val rect = svgViewBoxRect(fixed)
        assertTrue("右边界应扩到 300 以上，实际 ${rect[0] + rect[2]}", rect[0] + rect[2] > 300)
    }

    @Test
    fun figureStore增删改查与id不复用() {
        val root = tmpDir()
        val store = FigureStore(root)
        val fig = buildFunctionFigure(listOf("x^2-2"))
        assertEquals("fig1", nextFigureId(store.list()))
        store.save(FigureEntry("fig1", "抛物线", FunctionSpec(fig)))
        assertEquals(listOf("fig1"), store.list())
        assertEquals("[[fig1]]", store.find("fig1")?.reference)
        assertEquals("y=x^2-2", store.load(setOf("fig1"))["fig1"]?.function?.label)

        val raster = RasterSpec("fig2.png", 384, 120)
        val bytes = byteArrayOf(1, 2, 3, 4)
        store.save(FigureEntry("fig2", "相册图", raster), bytes)
        assertArrayEquals(bytes, store.readRaster(raster))
        assertEquals(2, store.listAll().size)
        assertEquals(1, store.loadRasterBytes(store.load(setOf("fig1", "fig2"))).size)

        // 先存 fig3 再删 fig2，验证「不复用空洞」：下一个 id 仍是 fig4。
        store.save(FigureEntry("fig3", "第三张", FunctionSpec(fig)))
        store.delete("fig2")
        assertNull(store.find("fig2"))
        assertFalse(store.rasterFile(raster).exists())
        assertEquals("fig4", nextFigureId(store.list()))
    }

    @Test
    fun figureStore坏索引回落空库() {
        val root = tmpDir()
        val dir = FigureStore(root).directory
        dir.mkdirs()
        File(dir, "index.json").writeText("{坏掉的 JSON")
        assertTrue(FigureStore(root).listAll().isEmpty())
    }
}
