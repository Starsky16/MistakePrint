package com.starksky16.mistake_print.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 输入预处理层单测（计划 §5.1a）。
//
// 语料原文不入库，所以这里用**内联摘录**覆盖语料里最刁钻的几行；真实语料的批量
// 回归走 `tool/corpus_check.dart`（默认读仓库外目录，目录不存在时跳过）。

/** 预处理 + 分词，返回 token 列表。 */
private fun tokensOf(raw: String, mode: OutputMode = OutputMode.fullText): List<Token> =
    tokenize(preprocess(raw, mode).text)

/** 公式通道的字符总数。 */
private fun mathChars(tokens: List<Token>): Int =
    tokens.filter { it.isMath }.fold(0) { sum, token -> sum + token.value.length }

/** 输入预处理单测：逐条平移自 test/unit/input_preprocess_test.dart。 */
class InputPreprocessTest {
    // 工序 0：已有定界符保护

    @Test
    fun `成对的美元定界符原样保留 旁边的裸 LaTeX 单独升级`() {
        val result = preprocess(
            """已知 """ + '$' + "x" + '$' + """ 满足 \frac{1}{2} 且 x > 0""",
            OutputMode.fullText,
        )

        assertEquals(1, result.report.protectedSpans)
        assertTrue(result.text.contains("""已知 """ + '$' + "x" + '$' + " 满足"))
        assertTrue(result.text.contains("""\(\frac{1}{2}\)"""))
    }

    @Test
    fun `双美元与方括号定界符都不会被二次包裹`() {
        val result = preprocess("""${'$'}${'$'}a+b${'$'}${'$'} 与 \[c+d\]""", OutputMode.fullText)

        assertEquals(2, result.report.protectedSpans)
        assertEquals("""${'$'}${'$'}a+b${'$'}${'$'} 与 \[c+d\]""", result.text)
    }

    @Test
    fun `未配对的定界符不算保护对象`() {
        val result = preprocess("""公式没闭合 """ + '$' + "x + 1", OutputMode.fullText)

        assertEquals(0, result.report.protectedSpans)
        assertTrue(result.text.contains("$" + "x + 1"))
    }

    @Test
    fun `价格不被当成公式`() {
        val result = preprocess("价格为 " + '$' + "5，另一个 " + '$' + "8", OutputMode.fullText)

        assertEquals(0, result.report.protectedSpans)
        assertEquals("价格为 " + '$' + "5，另一个 " + '$' + "8", result.text)
    }

    @Test
    fun `长得像价格的公式改写成圆括号形式 绕开价格启发式`() {
        val result = preprocess("""可得二面角为 """ + '$' + """150^\circ""" + '$' + "。", OutputMode.fullText)

        assertEquals(1, result.report.protectedSpans)
        assertEquals("""可得二面角为 \(150^\circ\)。""", result.text)
    }

    @Test
    fun `单数字的美元八不会与下一行的美元符错配`() {
        val tokens = tokensOf(
            "A. " + '$' + """ab""" + '$' + " 的最大值为 " + '$' + "8" + '$' +
                "\nB. " + '$' + """2a + b""" + '$' + " 的最小值为 " + '$' + "8" + '$',
        )
        val textChannel = tokens.filter { !it.isMath }.joinToString("") { it.value }

        assertFalse("落单的 `$` 会被印到热敏纸上", textChannel.contains('$'))
        assertEquals(4, tokens.filter { it.isMath }.size)
    }

    // 工序 1：行级清洗

    @Test
    fun `行首列表标记换成圆点 层级缩进保留`() {
        val result = preprocess(
            """-   \frac{\pi}{2} + \frac{\pi}{3}""" + "\n  * " + """\sin\theta""",
            OutputMode.fullText,
        )

        assertTrue(result.text.contains("""· \(\frac{\pi}{2} + \frac{\pi}{3}\)"""))
        assertTrue(result.text.contains("""  · \(\sin\theta\)"""))
    }

    @Test
    fun `emoji 被删掉并计数`() {
        val result = preprocess("✅ 最终答案：正确 ➡ 继续", OutputMode.fullText)

        assertEquals(2, result.report.emojiRemoved)
        assertEquals(" 最终答案：正确  继续", result.text)
    }

    @Test
    fun `连续空行折叠为一个 首尾空行去掉`() {
        val result = preprocess("\n\n第一行\n\n\n\n第二行\n\n", OutputMode.fullText)

        assertEquals("第一行\n\n第二行", result.text)
    }

    @Test
    fun `全角空格归一为半角`() {
        val result = preprocess("真数\u3000大于 0", OutputMode.fullText)

        assertEquals("真数 大于 0", result.text)
    }

    // 工序 2：整行公式

    @Test
    fun `不含正文的裸 LaTeX 行包成块级公式`() {
        val result = preprocess(
            """  y = \tan\left(2x + \frac{\pi}{4}\right)  """,
            OutputMode.fullText,
        )

        assertEquals(1, result.report.formulasSniffed)
        assertEquals("""${'$'}${'$'}y = \tan\left(2x + \frac{\pi}{4}\right)${'$'}${'$'}""", result.text)
    }

    @Test
    fun `汉字只出现在 text 花括号里时仍判为整行公式`() {
        val result = preprocess(
            """y = \tan\left(2x + \frac{\pi}{4}\right), \quad \text{其中} \quad t = 2x""",
            OutputMode.fullText,
        )

        assertEquals(1, result.report.formulasSniffed)
        assertTrue(result.text.startsWith("""${'$'}${'$'}y = \tan\left(2x"""))
    }

    @Test
    fun `英文句子不会被误判成公式`() {
        val result = preprocess("Step-by-step solution", OutputMode.fullText)

        assertEquals(0, result.report.formulasSniffed)
        assertEquals("Step-by-step solution", result.text)
    }

    // 工序 3：行内切分

    @Test
    fun `混合行里的 LaTeX 片段被包成行内公式`() {
        val result = preprocess("""两边同时加   \frac{\pi}{3}  ：""", OutputMode.fullText)

        assertEquals("""两边同时加   \(\frac{\pi}{3}\)  ：""", result.text)
    }

    @Test
    fun `孤立数字不升级`() {
        val result = preprocess("因为真数必须大于 0，两边乘以 2：", OutputMode.fullText)

        assertEquals(0, result.report.formulasSniffed)
        assertEquals("因为真数必须大于 0，两边乘以 2：", result.text)
    }

    @Test
    fun `弱运算符要凑够两个 且带数字或强运算符才升级`() {
        // 连字符单词有两个 `-` 但没数字，不进公式通道。
        assertEquals("AB /" + "/ DE", preprocess("AB /" + "/ DE", OutputMode.fullText).text)
        assertEquals("""\(4kπ + 5π/3\)""", preprocess("""4kπ + 5π/3""", OutputMode.fullText).text)
        assertEquals("∠A = 30°，AB", preprocess("∠A = 30°，AB", OutputMode.fullText).text)
    }

    // 输出模式

    @Test
    fun `题干模式只留解答分界之前的内容`() {
        val text = "求函数 y = \\sin x 的单调区间。\n\n解：\n\n第一步：求导\n\n\\cos x"
        val result = preprocess(text, OutputMode.stemOnly)

        assertTrue(result.text.contains("求函数"))
        assertFalse(result.text.contains("第一步"))
        assertEquals(3, result.report.paragraphsDropped)
    }

    @Test
    fun `全文模式原样通过`() {
        val text = "求函数 y = \\sin x 的单调区间。\n\n解：\n\n第一步：求导\n\n\\cos x"
        val result = preprocess(text, OutputMode.fullText)

        assertTrue(result.text.contains("第一步"))
        assertEquals(0, result.report.paragraphsDropped)
    }

    @Test
    fun `找不到分界时退化为全文并给出 warning`() {
        val result = preprocess("""求 """ + '$' + """\frac{AB}{DE}""" + '$' + " 的值。", OutputMode.stemOnly)

        assertTrue(result.report.warnings.isNotEmpty())
        assertTrue(result.text.contains('$' + """\frac{AB}{DE}""" + '$'))
    }

    @Test
    fun `模式名可往返存档 认不出来回落全文`() {
        assertEquals(OutputMode.stemOnly, OutputMode.fromName("stemOnly"))
        assertEquals(OutputMode.fullText, OutputMode.fromName("fullText"))
        assertEquals(OutputMode.fullText, OutputMode.fromName("乱七八糟"))
        assertEquals(OutputMode.fullText, OutputMode.fromName(null))
    }

    // 真实语料的批量回归只走 tool/corpus_check.dart（读仓库外目录），语料原文
    // 永不入库；这里用**合成样例**复刻它的结构特征。
    @Test
    fun `语料结构特征 公式通道不再为空 文本通道不再残留反斜杠命令`() {
        val sample = """
我们来一步步求函数

  y = \tan\left(2x + \frac{\pi}{4}\right)  

的单调区间。

第一步：确定定义域

因为正切函数要求   \cos\left(2x + \frac{\pi}{4}\right) \neq 0  ，所以：


2x + \frac{\pi}{4} \neq k\pi + \frac{\pi}{2}

-   \frac{\pi}{2} + \frac{\pi}{4} = \frac{3\pi}{4}  
""".trimIndent()
        val tokens = tokensOf(sample)

        assertTrue(mathChars(tokens) > 0)
        for (token in tokens.filter { !it.isMath }) {
            assertFalse(
                "文本通道残留了 LaTeX 命令：${token.value}",
                Regex("""\\[a-zA-Z]""").containsMatchIn(token.value),
            )
        }
    }

    @Test
    fun `语料结构特征 题干模式截到第一步之前`() {
        val sample = """
我们来一步步求函数

  y = \tan\left(2x + \frac{\pi}{4}\right)  

的单调区间。

第一步：确定定义域

因为正切函数要求   \cos\left(2x + \frac{\pi}{4}\right) \neq 0  ，所以：


2x + \frac{\pi}{4} \neq k\pi + \frac{\pi}{2}

-   \frac{\pi}{2} + \frac{\pi}{4} = \frac{3\pi}{4}  
""".trimIndent()
        val result = preprocess(sample, OutputMode.stemOnly)

        assertTrue(result.text.contains("的单调区间。"))
        assertFalse(result.text.contains("第一步"))
    }
}
