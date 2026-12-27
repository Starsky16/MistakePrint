package com.starksky16.mistake_print.native

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [GalleryStore] 的真机往返测试：写入 -> 列出 -> 读回 -> 单个删除 -> 全部删除。
 */
@RunWith(AndroidJUnit4::class)
class GalleryStoreInstrumentedTest {

    private lateinit var store: GalleryStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        store = GalleryStore(context)
        // API 24–28 写公共相册需要 WRITE_EXTERNAL_STORAGE；29+ 走 MediaStore 无需权限。
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            InstrumentationRegistry.getInstrumentation().grantRuntimePermission(
                context.packageName,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            )
        }
        // 先清空本应用此前留下的相册图片，保证断言只针对本次写入的数据。
        store.deleteAllImages()
    }

    @Test
    fun saveListReadDeleteRoundTrip() {
        val name = "mistake_print_test_${System.currentTimeMillis()}.png"
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        val saved = store.save(name, bytes)
        assertEquals(name, saved["name"])
        assertEquals(bytes.size.toLong(), saved["size"])
        val uri = saved["uri"] as? String
        assertTrue("保存结果应包含 uri", uri != null)

        val listed = store.listImages()
        assertEquals(1, listed.size)
        assertEquals(saved["id"], listed.first()["id"])
        assertEquals(saved["uri"], listed.first()["uri"])
        assertEquals(saved["name"], listed.first()["name"])
        assertEquals(saved["size"], listed.first()["size"])

        assertArrayEquals(bytes, store.readBytes(uri!!))
        assertEquals(1, store.deleteImage(uri))
        assertTrue(store.listImages().isEmpty())
    }

    @Test
    fun deleteAllImagesRemovesEverything() {
        val suffix = System.currentTimeMillis()
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        store.save("mistake_print_all_1_$suffix.png", bytes)
        store.save("mistake_print_all_2_$suffix.png", bytes)
        assertEquals(2, store.listImages().size)

        assertEquals(2, store.deleteAllImages())
        assertTrue(store.listImages().isEmpty())
    }
}
