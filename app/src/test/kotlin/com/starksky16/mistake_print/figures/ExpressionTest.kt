package com.starksky16.mistake_print.figures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.math.E
import kotlin.math.PI

/** 表达式引擎测试：归一化、解析、求值、定义域；逐条对齐 Dart 版 expression_test.dart。 */
class ExpressionTest {
    private fun assertClose(expected: Double, actual: Double?, epsilon: Double = 1e-9) {
        assertEquals(expected, actual ?: throw AssertionError("期望 $expected，实际 null"), epsilon)
    }

    @Test
    fun normalize保留合规表达式() {
        assertEquals("x^2-2", normalizeExpression("x^2-2"))
        assertEquals("sin(x)", normalizeExpression("sin(x)"))
        assertEquals("(x+1)", normalizeExpression(" (x+1) "))
    }

    @Test
    fun normalize补隐式乘号() {
        assertEquals("2*x", normalizeExpression("2x"))
        assertEquals("x*(x+1)", normalizeExpression("x(x+1)"))
        assertEquals("2*sin(x)", normalizeExpression("2sin(x)"))
        assertEquals("3*x^2", normalizeExpression("3x^2"))
        assertEquals("(x+1)*(x-1)", normalizeExpression("(x+1)(x-1)"))
    }

    @Test
    fun 函数名紧跟括号不补乘号() {
        assertEquals("sin(x)*cos(x)", normalizeExpression("sin(x)cos(x)"))
        assertEquals("sin(x)", normalizeExpression("sin(x)"))
    }

    @Test
    fun 拒绝白名单外字符() {
        assertThrows(IllegalArgumentException::class.java) { normalizeExpression("x&2") }
        assertThrows(IllegalArgumentException::class.java) { normalizeExpression("x[0]") }
        assertThrows(IllegalArgumentException::class.java) { normalizeExpression("x;y") }
    }

    @Test
    fun 拒绝未知函数与非法变量() {
        assertThrows(IllegalArgumentException::class.java) { normalizeExpression("foo(x)") }
        assertThrows(IllegalArgumentException::class.java) { normalizeExpression("y+1") }
    }

    @Test
    fun 拒绝空表达式() {
        assertThrows(IllegalArgumentException::class.java) { normalizeExpression("   ") }
    }

    @Test
    fun 四则运算与优先级() {
        assertClose(7.0, CompiledExpression.parse("1+2*3").eval(0.0))
        assertClose(9.0, CompiledExpression.parse("(1+2)*3").eval(0.0))
        assertClose(1.0, CompiledExpression.parse("8/4/2").eval(0.0))
        assertClose(-4.0, CompiledExpression.parse("1-2-3").eval(0.0))
    }

    @Test
    fun 乘方右结合且支持一元负号() {
        assertClose(512.0, CompiledExpression.parse("2^3^2").eval(0.0))
        assertClose(0.5, CompiledExpression.parse("2^-1").eval(0.0))
        assertClose(-9.0, CompiledExpression.parse("-x^2").eval(3.0))
    }

    @Test
    fun 变量与常量() {
        assertClose(7.0, CompiledExpression.parse("2x+1").eval(3.0))
        assertClose(PI, CompiledExpression.parse("pi").eval(0.0))
        assertClose(E, CompiledExpression.parse("e").eval(0.0))
    }

    @Test
    fun 一元函数() {
        assertClose(0.0, CompiledExpression.parse("sin(0)").eval(0.0))
        assertClose(1.0, CompiledExpression.parse("cos(0)").eval(0.0))
        assertClose(3.0, CompiledExpression.parse("sqrt(9)").eval(0.0))
        assertClose(3.0, CompiledExpression.parse("abs(-3)").eval(0.0))
        assertClose(1.0, CompiledExpression.parse("ln(e)").eval(0.0))
        assertClose(2.0, CompiledExpression.parse("lg(100)").eval(0.0))
        assertClose(3.0, CompiledExpression.parse("log(1000)").eval(0.0))
        assertClose(2.0, CompiledExpression.parse("floor(2.7)").eval(0.0))
        assertClose(3.0, CompiledExpression.parse("ceil(2.1)").eval(0.0))
        assertClose(-1.0, CompiledExpression.parse("sign(-5)").eval(0.0))
    }

    @Test
    fun 多参数函数() {
        assertClose(1024.0, CompiledExpression.parse("pow(2,10)").eval(0.0))
        assertClose(1.0, CompiledExpression.parse("min(3,1,2)").eval(0.0))
        assertClose(3.0, CompiledExpression.parse("max(3,1,2)").eval(0.0))
    }

    @Test
    fun 定义域外返回null() {
        assertNull(CompiledExpression.parse("sqrt(x)").eval(-1.0))
        assertNull(CompiledExpression.parse("ln(x)").eval(0.0))
        assertNull(CompiledExpression.parse("ln(x)").eval(-1.0))
        assertNull(CompiledExpression.parse("1/x").eval(0.0))
        assertNull(CompiledExpression.parse("arcsin(x)").eval(2.0))
        assertNull(CompiledExpression.parse("arccos(x)").eval(-2.0))
    }

    @Test
    fun 负底数非整数次幂无定义() {
        assertNull(CompiledExpression.parse("x^0.5").eval(-4.0))
        assertClose(16.0, CompiledExpression.parse("x^2").eval(-4.0))
    }

    @Test
    fun 语法错误报中文() {
        assertThrows(IllegalArgumentException::class.java) { CompiledExpression.parse("x+") }
        assertThrows(IllegalArgumentException::class.java) { CompiledExpression.parse("(x+1") }
        assertThrows(IllegalArgumentException::class.java) { CompiledExpression.parse("sin") }
        assertThrows(IllegalArgumentException::class.java) { CompiledExpression.parse("pow(2)") }
    }
}
