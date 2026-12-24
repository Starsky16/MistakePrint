// 平移状态持有逻辑的单测：监听回调替代 ChangeNotifier，默认档案与通知顺序对齐 Dart 版。

package com.starksky16.mistake_print.state

import com.starksky16.mistake_print.profiles.ProfileStore
import com.starksky16.mistake_print.profiles.ThinLinePreset
import com.starksky16.mistake_print.profiles.applyThinLinePreset
import com.starksky16.mistake_print.profiles.kPaperangP1Default
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProfileControllerTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `首次 load 之前是保守默认值 且尚未加载`() {
        val controller = ProfileController(
            File(temp.root, ProfileStore.kFileName),
            File(temp.root, AppPrefsStore.kFileName),
        )
        assertEquals(kPaperangP1Default, controller.profile)
        assertFalse(controller.isLoaded)
    }

    @Test
    fun `load 读存档并通知监听者`() {
        val store = ProfileStore(temp.root)
        val custom = kPaperangP1Default.copyWith(dpi = 300)
        store.save(custom)

        val controller = ProfileController(
            File(temp.root, ProfileStore.kFileName),
            File(temp.root, AppPrefsStore.kFileName),
        )
        var notified = 0
        controller.addListener { notified++ }
        controller.load()

        assertTrue(controller.isLoaded)
        assertEquals(300, controller.profile.dpi)
        assertEquals(1, notified)
    }

    @Test
    fun `update 先通知后落盘 移除监听后不再回调`() {
        val controller = ProfileController(
            File(temp.root, ProfileStore.kFileName),
            File(temp.root, AppPrefsStore.kFileName),
        )
        val events = mutableListOf<String>()
        val listener: () -> Unit = { events.add("通知") }
        controller.addListener(listener)
        controller.update(kPaperangP1Default.copyWith(dpi = 300))

        assertEquals(listOf("通知"), events)
        assertEquals(300, ProfileStore(temp.root).load().dpi)

        controller.removeListener(listener)
        controller.update(kPaperangP1Default.copyWith(dpi = 203))
        assertEquals(listOf("通知"), events)
    }

    @Test
    fun `setThinLinePreset 与 resetToDefault 行为与 Dart 版一致`() {
        val controller = ProfileController(
            File(temp.root, ProfileStore.kFileName),
            File(temp.root, AppPrefsStore.kFileName),
        )
        val aggressive = applyThinLinePreset(kPaperangP1Default, ThinLinePreset.AGGRESSIVE)
        controller.setThinLinePreset(ThinLinePreset.AGGRESSIVE)
        assertEquals(aggressive, controller.profile)
        assertNull(controller.thinLinePreset)

        controller.resetToDefault()
        assertEquals(kPaperangP1Default, controller.profile)
    }
}
