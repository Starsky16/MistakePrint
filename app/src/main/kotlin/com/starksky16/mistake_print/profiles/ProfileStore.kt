package com.starksky16.mistake_print.profiles

import java.io.File

/** Profile 的持久化：应用私有目录下的单个 JSON 文件（计划 §5.5）。
 *
 * 没有引 `shared_preferences`（P3 实施笔记 D1）：档案是结构化数据，JSON 文件
 * 既能被开发者模式直接查看与导出，也省掉一个原生依赖。
 *
 * @param dir 存档根目录，由调用方传入（Android 上是应用支持目录 `filesDir`，清缓存不会丢）。
 */
class ProfileStore(private val dir: File) {
    companion object {
        const val kFileName = "profile.json"
    }

    /** 存档文件路径。不创建目录，由 [save] 负责。 */
    fun file(): File = File(dir, kFileName)

    /** 读取存档。
     *
     * 文件不存在、内容被截断、版本不符时一律回落到 [kPaperangP1Default] —— 档案是
     * 设置页可随时重设、开发者模式可一键重置的数据，坏了就重来，不值得为它中断启动。
     */
    fun load(): PaperProfile {
        val target = file()
        if (!target.exists()) return kPaperangP1Default
        return decodeProfileJson(target.readText()) ?: kPaperangP1Default
    }

    /** 写入存档。 */
    fun save(profile: PaperProfile) {
        val target = file()
        target.parentFile?.mkdirs()
        target.writeText(encodeProfileJson(profile))
    }
}
