package com.starksky16.mistake_print.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathBreakTest {
    /** 用可预测的线性测量代替 JNI，便于在无原生库的 JVM 环境验证切分逻辑。 */
    private fun fakeMeasure(tex: String, fontSizePx: Float, displayMode: Boolean): MathBreak.Size =
        MathBreak.Size(tex.length * 10f, fontSizePx * 2)

    @Test
    fun `超宽公式按关系符切分且每段不超过目标宽度`() {
        val tex = """a+b+c = \frac{1}{2} + \sqrt{x^2+y^2} + \alpha + \beta + \gamma"""
        val plan = MathBreak.plan(
            latex = tex,
            maxWidthPx = 120f,
            fontSizePx = 24f,
            measurer = ::fakeMeasure,
        )
        assertTrue(plan.parts.size > 1)
        assertEquals(null, plan.warning)
        plan.parts.forEach { assertTrue(fakeMeasure(it, 24f, false).width <= 120f) }
    }

    @Test
    fun `断不开时整体缩放并给出告警而不裁切`() {
        val tex = """\frac{\frac{\frac{a}{b}}{c}}{\frac{d}{e}}"""
        val plan = MathBreak.plan(
            latex = tex,
            maxWidthPx = 50f,
            fontSizePx = 24f,
            measurer = ::fakeMeasure,
        )
        assertNotNull(plan.warning)
        assertTrue(plan.scale < 1f)
        assertEquals(listOf(tex), plan.parts)
    }

    @Test
    fun `宽度足够时不切分`() {
        val tex = """\frac{a}{b}"""
        val plan = MathBreak.plan(
            latex = tex,
            maxWidthPx = 500f,
            fontSizePx = 24f,
            measurer = ::fakeMeasure,
        )
        assertEquals(listOf(tex), plan.parts)
        assertEquals(1f, plan.scale, 0.0001f)
        assertEquals(null, plan.warning)
    }
}
