package com.starksky16.mistake_print.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分词器单测：逐条平移自 test/unit/tokenizer_test.dart。 */
class TokenizerTest {
    // 分词：定界符

    @Test
    fun `美元定界符切出行内公式`() {
        val tokens = tokenize("设 " + '$' + "x" + '$' + " 为正数")
        assertEquals(
            listOf(TokenKind.text, TokenKind.inlineMath, TokenKind.text),
            tokens.map { it.kind },
        )
        assertEquals("设 ", tokens[0].value)
        assertEquals("x", tokens[1].value)
        assertEquals(" 为正数", tokens[2].value)
    }

    @Test
    fun `双美元定界符切出块级公式且长定界符优先`() {
        val tokens = tokenize("$$" + """\frac{a}{b}""" + "$$")
        assertEquals(1, tokens.size)
        assertEquals(TokenKind.blockMath, tokens.single().kind)
        assertEquals("""\frac{a}{b}""", tokens.single().value)
    }

    @Test
    fun `方括号等价块级 圆括号等价行内`() {
        val block = tokenize("""\[a+b\]""")
        assertEquals(TokenKind.blockMath, block.single().kind)
        assertEquals("a+b", block.single().value)

        val inline = tokenize("""\(a+b\)""")
        assertEquals(TokenKind.inlineMath, inline.single().kind)
        assertEquals("a+b", inline.single().value)
    }

    @Test
    fun `公式内不嵌套 公式内的定界符即结束`() {
        val tokens = tokenize("\$\$a" + '$' + "b\$\$")
        assertEquals(TokenKind.blockMath, tokens.single().kind)
        assertEquals("a" + '$' + "b", tokens.single().value)
    }

    @Test
    fun `text 花括号内的美元符不结束公式`() {
        val tokens = tokenize("""$""" + """\text{价格 ${'$'}5}""" + '$')
        assertEquals(TokenKind.inlineMath, tokens.single().kind)
        assertEquals("""\text{价格 ${'$'}5}""", tokens.single().value)
    }

    @Test
    fun `花括号内的 @ 与转义括号不影响结束判定`() {
        val tokens = tokenize("""$""" + """a\{b\}c""" + '$' + " 后续")
        assertEquals(TokenKind.inlineMath, tokens.first().kind)
        assertEquals("""a\{b\}c""", tokens.first().value)
        assertEquals(" 后续", tokens.last().value)
    }

    @Test
    fun `花括号未闭合时不会误判为结束`() {
        val tokens = tokenize("""$""" + """\frac{a}{b}""" + '$' + "x")
        assertEquals(TokenKind.inlineMath, tokens.first().kind)
        assertEquals("""\frac{a}{b}""", tokens.first().value)
        assertEquals("x", tokens.last().value)
    }

    // 分词：转义与字面量

    @Test
    fun `转义美元符输出字面量且不进入公式`() {
        val tokens = tokenize("""价格 \$100""")
        assertEquals(TokenKind.text, tokens.single().kind)
        assertEquals("""价格 $100""", tokens.single().value)
    }

    @Test
    fun `转义反斜杠与花括号输出字面量`() {
        val tokens = tokenize("""a\\b\{c\}""")
        assertEquals("""a\b{c}""", tokens.single().value)
    }

    @Test
    fun `价格启发式 美元符后紧跟数字且前一字符是空白或中文则视为字面量`() {
        val tokens = tokenize("价格为 " + '$' + "5，另一个 " + '$' + "8")
        assertEquals(TokenKind.text, tokens.single().kind)
        assertEquals("价格为 " + '$' + "5，另一个 " + '$' + "8", tokens.single().value)
    }

    @Test
    fun `开头即美元符加数字按字面量处理`() {
        val tokens = tokenize("$" + "5 元")
        assertEquals(TokenKind.text, tokens.single().kind)
    }

    @Test
    fun `美元符后是字母时不触发价格启发式`() {
        val tokens = tokenize("设" + '$' + "x" + '$' + "为正数")
        assertEquals(TokenKind.inlineMath, tokens[1].kind)
        assertEquals("x", tokens[1].value)
    }

    @Test
    fun `全角与半角原样保留`() {
        val tokens = tokenize("ＡＢＣ abc")
        assertEquals("ＡＢＣ abc", tokens.single().value)
    }

    // 分词：价格启发式不吞掉真公式（E5 回归）

    @Test
    fun `数字与 pi neq 等开头的行内公式全部进入公式通道`() {
        val tokens = tokenize(
            """比较 """ + '$' + """\sqrt{8}""" + '$' + """ 与 """ + '$' + """2\sqrt{2}""" + '$' +
                """ 的大小；已知 """ + '$' + """\pi\approx 3.14""" + '$' +
                """，判断 """ + '$' + """1\neq 2""" + '$' + "。",
        )
        val math = tokens.filter { it.isMath }
        assertEquals(
            "4 个行内公式都应完整进入公式通道",
            listOf("""\sqrt{8}""", """2\sqrt{2}""", """\pi\approx 3.14""", """1\neq 2"""),
            math.map { it.value },
        )

        val textChannel = tokens.filter { !it.isMath }.joinToString("") { it.value }
        assertFalse("落单的 `$` 会原样印到热敏纸上", textChannel.contains('$'))
        assertFalse("文本通道不应残留 LaTeX 命令", Regex("""\\[a-zA-Z]""").containsMatchIn(textChannel))
    }

    // 分词：未闭合

    @Test
    fun `lenient 退化为纯文本并带 warning`() {
        val tokens = tokenize("未闭合 " + '$' + "x")
        assertEquals(TokenKind.text, tokens.single().kind)
        assertEquals("未闭合 " + '$' + "x", tokens.single().value)
        assertNotNull(tokens.single().warning)
    }

    @Test
    fun `strict 抛 FormatException`() {
        assertThrows(FormatException::class.java) {
            tokenize("未闭合 " + '$' + "x", strict = true)
        }
    }

    // 分词：结构

    @Test
    fun `文本 token 保留换行 段落切分交给版式层`() {
        val tokens = tokenize("第一行\n第二行")
        assertEquals("第一行\n第二行", tokens.single().value)
    }

    @Test
    fun `空输入返回空列表`() {
        assertTrue(tokenize("").isEmpty())
    }

    @Test
    fun `题图引用独立成块且优先于定界符`() {
        val tokens = tokenize("如图 [[fig1]] 与 " + '$' + "x^2" + '$' + " 以及 [[fig_2]]")
        assertEquals(
            listOf(
                TokenKind.text,
                TokenKind.figure,
                TokenKind.text,
                TokenKind.inlineMath,
                TokenKind.text,
                TokenKind.figure,
            ),
            tokens.map { it.kind },
        )
        assertEquals("fig1", tokens[1].value)
        assertEquals("fig_2", tokens[5].value)
        assertFalse(tokens[1].isMath)
    }

    @Test
    fun `多段混排顺序正确`() {
        val tokens = tokenize("前 " + '$' + "a" + '$' + " 中 \$\$b\$\$ 后")
        assertEquals(
            listOf(
                TokenKind.text,
                TokenKind.inlineMath,
                TokenKind.text,
                TokenKind.blockMath,
                TokenKind.text,
            ),
            tokens.map { it.kind },
        )
    }
}
