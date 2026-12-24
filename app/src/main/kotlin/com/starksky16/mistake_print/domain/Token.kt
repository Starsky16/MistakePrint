package com.starksky16.mistake_print.domain

/** 词法单元类型（计划 §5.1）。 */
enum class TokenKind {
    /** 普通文本（其中可能含 `\n` 段落换行）。 */
    text,

    /** 行内公式（`$…$` 或 `\(…\)`）。 */
    inlineMath,

    /** 块级公式（`$$…$$` 或 `\[…\]`）。 */
    blockMath,
}

/** 分词结果中的一个单元。
 *
 * 纯数据，不持有任何渲染资源：分词器可脱离 Flutter 单独测试。
 */
data class Token(
    val kind: TokenKind,
    /** [TokenKind.text] 时是字面量文本；公式时是**不含定界符**的 TeX 源码。 */
    val value: String,
    /** 需要提醒用户的问题（例如公式未闭合），正常为 null。 */
    val warning: String? = null,
) {
    /** 是否为公式通道（行内或块级）。 */
    val isMath: Boolean
        get() = kind != TokenKind.text

    override fun toString(): String = "Token(${kind.name}, $value)"
}
