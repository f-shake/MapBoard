package com.fshake.mapboard.data.project

import com.fshake.mapboard.contract.layers.LayersJsonPatcher.Patch
import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * layers.json 写回：内容不变不写、每次写前留备份、备份轮转、损坏时能回到最新备份。
 */
class LayersJsonStoreTest {

    private lateinit var dir: File
    private lateinit var file: File

    private val sample = """
        {
          "SelectedIndex": 0,
          "Layers": [
            {"Name": "道路", "SourceName": "T1", "LayerVisible": true},
            {"Name": "水系", "SourceName": "T2", "LayerVisible": false}
          ]
        }
    """.trimIndent()

    @BeforeEach
    fun setUp() {
        dir = Files.createTempDirectory("layers-store").toFile()
        file = File(dir, "layers.json").apply { writeText(sample) }
    }

    private fun store(keep: Int = 3) = LayersJsonStore(file, keepBackups = keep)

    @Test
    fun `crlf files stay crlf after write`() {
        // 实测：桌面写的是 CRLF，我们写 LF 会让 diff 整篇标红
        file.writeText(sample.replace("\n", "\r\n"))

        assertTrue(store().apply(listOf(Patch.SetVisible("T1", false))))
        assertTrue(file.readText().contains("\r\n"), "应沿用原文件的 CRLF")
    }

    @Test
    fun `missing file is a no-op`() {
        file.delete()

        assertFalse(store().apply(listOf(Patch.SetVisible("T1", false))))
        assertNull(store().readText())
    }

    @Test
    fun `patching writes the file and leaves a backup`() {
        assertTrue(store().apply(listOf(Patch.SetVisible("T1", false))))

        assertTrue(file.readText().contains("\"LayerVisible\": false"))
        assertEquals(1, store().backups().size)
        // 备份里是改之前的内容
        assertTrue(store().backups().first().readText().contains("\"LayerVisible\": true"))
    }

    @Test
    fun `identical content is not written and produces no backup`() {
        assertFalse(store().apply(listOf(Patch.SetVisible("T1", true))))

        assertEquals(0, store().backups().size)
    }

    @Test
    fun `empty patch list does nothing`() {
        assertFalse(store().apply(emptyList()))
        assertEquals(0, store().backups().size)
    }

    @Test
    fun `backups rotate and keep the newest`() {
        val store = store(keep = 2)
        repeat(5) { index ->
            // 每次改一个不同的值，保证内容真的变了
            store.apply(listOf(Patch.SetSelectedIndex(index + 1)))
        }

        assertEquals(2, store.backups().size)
        assertTrue(file.readText().contains("\"SelectedIndex\": 5"))
    }

    @Test
    fun `broken file can be restored from the latest backup`() {
        val store = store()
        store.apply(listOf(Patch.SetVisible("T1", false)))
        // 模拟被外部改坏
        file.writeText("{坏掉了")

        assertTrue(store.restoreLatestBackup())
        assertTrue(file.readText().contains("\"LayerVisible\": true"))
    }

    @Test
    fun `restore without any backup reports failure`() {
        assertFalse(store().restoreLatestBackup())
    }
}

