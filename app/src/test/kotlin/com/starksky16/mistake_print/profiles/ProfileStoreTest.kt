package com.starksky16.mistake_print.profiles

import com.starksky16.mistake_print.render.raster.kStrictThreshold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

// P3 Profile 持久化与状态共享测试（计划 P3 实施笔记 §3 提交 3）。
//
// 全程注入临时目录，不碰 path_provider 的平台通道：这些用例要能在
// JVM 单测里直接跑，不需要 Android 环境。

class ProfileStoreTest {
    @get:Rule
    val tempRoot = TemporaryFolder()

    private lateinit var store: ProfileStore

    @Before
    fun setUp() {
        store = ProfileStore(tempRoot.root)
    }

    @Test
    fun 存档写在注入目录下的profilejson() {
        val file = store.file()
        assertEquals(
            tempRoot.root.path + File.separator + ProfileStore.kFileName,
            file.path,
        )

        store.save(kPaperangP1Default)
        assertTrue(file.exists())
    }

    @Test
    fun 写进去什么就读出什么() {
        val saved = kPaperangP1Default.copyWith(
            printableDotsWidth = 372,
            bodyFontPx = 24.0,
            isCalibrated = true,
        )
        store.save(saved)

        val loaded = store.load()
        assertEquals(372, loaded.printableDotsWidth)
        assertEquals(24.0, loaded.bodyFontPx, 0.0)
        assertTrue(loaded.isCalibrated)
    }

    @Test
    fun 机型选中态跨重启恢复存P2预设后按id查表命中() {
        store.save(kPaperangP2Default)

        val loaded = store.load()
        assertEquals("paperang-p2", loaded.id)
        // 设置页「机型」下拉的选中态就是靠这一步反查恢复的。
        assertSame(kPaperangP2Default, builtInProfileById(loaded.id))
    }

    @Test
    fun 存档不存在或内容坏掉时回落到默认档案不抛() {
        assertEquals(
            kPaperangP1Default.printableDotsWidth,
            store.load().printableDotsWidth,
        )

        store.file().writeText("{ 半个 JSON")
        assertEquals(kPaperangP1Default.threshold, store.load().threshold)
    }

    @Test
    fun 档位落盘后能反查回档位() {
        store.save(applyThinLinePreset(kPaperangP1Default, ThinLinePreset.OFF))
        val loaded = store.load()
        assertFalse(loaded.protectStructureLines)
        assertEquals(kStrictThreshold, loaded.threshold)
        assertEquals(ThinLinePreset.OFF, detectThinLinePreset(loaded))
    }
}
