package com.starksky16.mistake_print.render

/** 现场编写的典型题样例（原 mistake-corpus 目录已不存在），用于 P0 对比与断行回归。 */
object SampleCorpus {
    val formulas = listOf(
        """\frac{-b \pm \sqrt{b^2-4ac}}{2a}""",
        """\int_0^1 x^2 dx""",
        """\sum_{i=1}^n i^2""",
        """\begin{aligned} a &= b + c \\ d &= e - f \end{aligned}""",
        """\text{已知 } \angle ABC = 90^\circ""",
        """\ce{H2SO4 + 2NaOH -> Na2SO4 + 2H2O}""",
    )

    /** 与 `test/fonts/cmap_coverage_test.dart` 的 kTextbookSymbols 清单保持一致。 */
    const val textbookSymbols = "▱≌∽⌢①②③④⑤⑥⑦⑧⑨⑩"
}
