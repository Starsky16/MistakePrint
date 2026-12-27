package com.starksky16.mistake_print.figures

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** 题图库中的一项。
 *
 * 只存**规格**（表达式与值域，或位图文件名），不存像素意义上的「成品图」：
 * - 函数图在排版时按当时的宽度现画，换机型、改显示宽都不糊，库里一条几百字节；
 * - 位图的像素单独落在 `figures/` 下，条目里只记文件名与原始尺寸。
 */
data class FigureEntry(
    val id: String,
    val name: String,
    val spec: FigureSpec,
) {
    /** 引用文本：题干里写这个就能插到此处。 */
    val reference: String get() = "[[$id]]"

    val function: FunctionFigure?
        get() = (spec as? FunctionSpec)?.figure

    val raster: RasterSpec?
        get() = spec as? RasterSpec

    fun toMeta(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("kind", spec.kind)
        // 统一叫 `figure`：旧记录（第一期只有函数图）本来就是这个名字，
        // 不必为新增图源引入第二套键，读的时候按 kind 分派即可。
        put("figure", spec.toJson())
        put("updatedAt", Instant.now().toString())
    }

    companion object {
        /** 从索引项还原；兼容第一期没有 `kind` 字段的旧记录（那时唯一类型是函数图）。 */
        fun fromMeta(meta: JSONObject): FigureEntry? {
            val raw = meta.optJSONObject("figure") ?: return null
            val kind = meta.optString("kind", FunctionSpec.kindName)
            val spec = FigureSpec.fromJson(kind, raw) ?: return null
            val id = meta.optString("id", "")
            return FigureEntry(
                id = id,
                name = meta.optString("name", id),
                spec = spec,
            )
        }
    }
}

/** 题图库：`<root>/figures/index.json` + 位图文件。
 *
 * 与 `ProfileStore` 同一条思路：结构化数据落 JSON 文件，不引数据库。
 */
class FigureStore(private val root: File) {
    val directory: File get() = File(root, "figures")
    private val index: File get() = File(directory, "index.json")

    fun rasterFile(spec: RasterSpec): File = File(directory, spec.file)

    /** 读索引；文件缺失或内容坏掉时返回空表（图形库坏了就当空库重来，不中断启动）。 */
    private fun readIndex(): List<JSONObject> {
        val f = index
        if (!f.exists()) return emptyList()
        val raw = f.readText()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 原子替换：先写临时文件再改名，避免中途被杀留下半截索引。 */
    private fun writeIndex(items: List<JSONObject>) {
        directory.mkdirs()
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        val tmp = File(index.path + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(index)) {
            // 某些 Android 文件系统上 renameTo 覆盖已有文件会失败，退回落盘再删临时文件。
            index.writeText(arr.toString())
            tmp.delete()
        }
    }

    /** 保存（同 id 覆盖）。
     *
     * 位图图源要把像素一起交进来（[rasterPng]），先落盘再写索引：反过来的话中途
     * 失败会留下「索引说有图、文件却没有」的坏记录。
     */
    fun save(entry: FigureEntry, rasterPng: ByteArray? = null) {
        val spec = entry.raster
        if (spec != null) {
            if (rasterPng == null) {
                val file = rasterFile(spec)
                if (!file.exists()) throw IllegalArgumentException("位图 ${spec.file} 还没有像素数据")
            } else {
                directory.mkdirs()
                rasterFile(spec).writeBytes(rasterPng)
            }
        }
        val items = readIndex().toMutableList()
        items.removeAll { it.optString("id") == entry.id }
        items.add(entry.toMeta())
        writeIndex(items)
    }

    fun find(id: String): FigureEntry? {
        for (meta in readIndex()) {
            if (meta.optString("id") == id) return FigureEntry.fromMeta(meta)
        }
        return null
    }

    /** 全部 id（按索引顺序，即保存顺序）。 */
    fun list(): List<String> = readIndex().map { it.optString("id") }

    fun listAll(): List<FigureEntry> = readIndex().mapNotNull { FigureEntry.fromMeta(it) }

    /** 批量取图形，给出图用；缺失或旧格式的 id 直接跳过。 */
    fun load(ids: Iterable<String>): Map<String, FigureEntry> {
        val wanted = ids.toSet()
        if (wanted.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, FigureEntry>()
        for (meta in readIndex()) {
            val id = meta.optString("id")
            if (!wanted.contains(id)) continue
            FigureEntry.fromMeta(meta)?.let { result[id] = it }
        }
        return result
    }

    /** 读一张位图的原始字节；文件缺失返回 null（不抛，交给版式画占位）。 */
    fun readRaster(spec: RasterSpec): ByteArray? {
        val file = rasterFile(spec)
        return if (file.exists()) file.readBytes() else null
    }

    fun loadRasterBytes(entries: Map<String, FigureEntry>): Map<String, ByteArray> =
        entries.mapNotNull { (id, entry) ->
            val spec = entry.raster ?: return@mapNotNull null
            val bytes = readRaster(spec) ?: return@mapNotNull null
            id to bytes
        }.toMap()

    /** 删除：删索引项，位图的像素文件一并删掉。 */
    fun delete(id: String) {
        val items = readIndex()
        for (meta in items) {
            if (meta.optString("id") != id) continue
            val spec = FigureEntry.fromMeta(meta)?.raster
            if (spec != null) {
                val file = rasterFile(spec)
                // 文件已不在也算删成功：索引才是事实源，孤儿文件不该阻塞删除。
                if (file.exists()) file.delete()
            }
            break
        }
        val kept = items.filter { it.optString("id") != id }
        writeIndex(kept)
    }
}

/** 下一个可用的题图 id：取已有 `figN` 的最大 N 加一。
 *
 * 不复用空洞（删掉 fig2 后新图仍是 fig4）：题干里可能还留着旧引用，
 * 复用 id 会让旧引用突然指向一张完全不同的图。
 */
fun nextFigureId(existing: Iterable<String>): String {
    val pattern = Regex("^fig(\\d+)$")
    var max = 0
    for (id in existing) {
        val value = pattern.matchEntire(id)?.groupValues?.get(1)?.toIntOrNull() ?: continue
        if (value > max) max = value
    }
    return "fig${max + 1}"
}
