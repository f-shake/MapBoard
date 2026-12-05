package com.fshake.mapboard.data.project

import com.fshake.mapboard.domain.error.ProjectError
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 导入：解包、校验、原子替换、失败保留原工程。
 *
 * 这些分支在设备上很难造出来（要真的弄坏包 / 写满磁盘），所以放在 JVM 里跑。
 */
class MbmpkgImporterTest {

    @TempDir
    lateinit var temp: File

    private val layersJson = """{"Layers":[{"Name":"图层一","SourceName":"T1"}]}"""
    private val geodatabase = ByteArray(4096) { (it % 251).toByte() }

    private fun paths(): ProjectPaths = ProjectPaths(
        dataDir = File(temp, "data"),
        prefsDir = File(temp, "prefs"),
    ).apply { ensure() }

    private fun packageFile(
        layers: String? = layersJson,
        database: ByteArray? = geodatabase,
        extra: Map<String, String> = emptyMap(),
    ): File {
        val file = File(temp, "包.mbmpkg")
        ZipOutputStream(file.outputStream()).use { zip ->
            layers?.let {
                zip.putNextEntry(ZipEntry("layers.json"))
                zip.write(it.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            database?.let {
                zip.putNextEntry(ZipEntry("layers.geodatabase"))
                zip.write(it)
                zip.closeEntry()
            }
            extra.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun validPackageIsUnpackedByteIdentical() {
        val paths = paths()
        val error = MbmpkgImporter(paths).import(packageFile(), "包")

        assertNull(error)
        assertEquals(layersJson, paths.layersJson.readText(Charsets.UTF_8))
        assertTrue(paths.geodatabase.readBytes().contentEquals(geodatabase))
        // metaFile 是非空 getter，assertNotNull 恒真；要看它到底写没写盘、内容对不对
        assertTrue(paths.metaFile.isFile, "导入后应写出工程元数据")
        assertTrue(paths.metaFile.readText(Charsets.UTF_8).contains("包"), "元数据里应有包名")
    }

    @Test
    fun packageWithoutLayersJsonIsRejected() {
        val paths = paths()

        val error = MbmpkgImporter(paths).import(packageFile(layers = null), "包")

        assertTrue(error is ProjectError.NoLayersJson, "实际错误：$error")
    }

    @Test
    fun unknownEntriesAreIgnored() {
        val paths = paths()
        MbmpkgImporter(paths).import(packageFile(extra = mapOf("readme.txt" to "x")), "包")

        assertEquals(
            setOf("layers.json", "layers.geodatabase"),
            paths.root.listFiles()?.map { it.name }?.toSet(),
        )
    }

    @Test
    fun packageWithoutGeodatabaseIsRejected() {
        val paths = paths()

        val error = MbmpkgImporter(paths).import(packageFile(database = null), "包")

        assertTrue(error is ProjectError.NoGeodatabase)
    }

    @Test
    fun notAZipIsRejected() {
        val paths = paths()
        val file = File(temp, "坏.mbmpkg").apply { writeText("这不是 zip") }

        val error = MbmpkgImporter(paths).import(file, "坏")

        assertTrue(error is ProjectError.NotZip)
    }

    @Test
    fun corruptLayersJsonIsRejected() {
        val paths = paths()

        val error = MbmpkgImporter(paths).import(packageFile(layers = """{"Layers":"不是数组"}"""), "包")

        // 以前写成 “LayersDecode || NotZip”，换成别的错误码也能通过，等于没断言
        assertTrue(error is ProjectError.LayersDecode, "实际错误：$error")
    }

    @Test
    fun unsafeEntryIsRejected() {
        val paths = paths()

        val error = MbmpkgImporter(paths).import(
            packageFile(extra = mapOf("../evil.txt" to "x")),
            "包",
        )

        assertTrue(error is ProjectError.UnsafeEntry)
    }

    @Test
    fun failedImportKeepsPreviousProject() {
        val paths = paths()
        val importer = MbmpkgImporter(paths)
        assertNull(importer.import(packageFile(), "旧包"))
        val oldJson = paths.layersJson.readText(Charsets.UTF_8)

        val error = importer.import(packageFile(layers = "{坏}"), "新包")

        assertTrue(error != null)
        assertEquals(oldJson, paths.layersJson.readText(Charsets.UTF_8))
    }

    @Test
    fun importReplacesPreviousProject() {
        val paths = paths()
        val importer = MbmpkgImporter(paths)
        importer.import(packageFile(), "旧包")
        val newJson = """{"Layers":[{"Name":"二层","SourceName":"T2"}]}"""

        assertNull(importer.import(packageFile(layers = newJson), "新包"))
        assertEquals(newJson, paths.layersJson.readText(Charsets.UTF_8))
        // 回滚点要留到调用方回读成功之后：那之前就把旧工程删掉，"替换成功但读不出来"会两个都没有
        assertTrue(paths.backupRoot.isDirectory, "回读之前必须保留旧工程")
        importer.commitImport()
        assertTrue(paths.backupRoot.listFiles().isNullOrEmpty(), "commit 之后应丢掉回滚点")
    }

    @Test
    fun rollbackRestoresPreviousProject() {
        val paths = paths()
        val importer = MbmpkgImporter(paths)
        importer.import(packageFile(), "旧包")
        val oldJson = paths.layersJson.readText(Charsets.UTF_8)

        importer.import(
            packageFile(layers = """{"Layers":[{"Name":"二层","SourceName":"T2"}]}"""),
            "新包",
        )
        importer.rollbackImport()

        assertEquals(oldJson, paths.layersJson.readText(Charsets.UTF_8))
    }

    @Test
    fun tempDirectoryIsCleanedUp() {
        val paths = paths()

        MbmpkgImporter(paths).import(packageFile(), "包")

        assertTrue(paths.importTmpRoot.listFiles().isNullOrEmpty())
    }
}
