package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.pkg.PackageErrorCode
import com.fshake.mapboard.contract.pkg.PackageInspection
import com.fshake.mapboard.contract.pkg.PackageInspectionException
import com.fshake.mapboard.contract.pkg.PackageInspectionResult
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** .mbmpkg 只读检查的用例：临时目录现造 zip，不往仓库里塞二进制。 */
class PackageInspectionTest {

    @TempDir
    lateinit var tempDir: File

    private fun zip(name: String, entries: Map<String, ByteArray>): File {
        val file = File(tempDir, name)
        ContractTestFixtures.writeZip(file, entries)
        return file
    }

    private fun layersBytes(json: String): ByteArray = json.toByteArray(Charsets.UTF_8)

    private fun modernLayersJson(): String =
        ContractTestFixtures.layersJson(ContractTestFixtures.layer("A", "T1"))

    private fun inspect(file: File): PackageInspectionResult = PackageInspection.inspect(file)

    private fun invalid(file: File): PackageInspectionException = when (val result = inspect(file)) {
        is PackageInspectionResult.Valid -> throw AssertionError("预期检查失败，实际通过")
        is PackageInspectionResult.Invalid -> result.error
    }

    @Test
    fun validModernPackageIsAccepted() {
        val file = zip(
            "modern.mbmpkg",
            mapOf(
                "layers.geodatabase" to byteArrayOf(1, 2, 3),
                "layers.json" to layersBytes(modernLayersJson()),
            ),
        )
        val result = inspect(file)
        assertTrue(result is PackageInspectionResult.Valid)
        val contents = (result as PackageInspectionResult.Valid).contents
        assertEquals(2, contents.entryNames.size)
        assertTrue(contents.hasGeodatabase)
        assertFalse(contents.layersJsonBytes.isEmpty())
    }

    @Test
    fun missingLayersJsonIsRejected() {
        val file = zip("no-layers-json.mbmpkg", mapOf("layers.geodatabase" to byteArrayOf(1)))
        val error = invalid(file)
        assertEquals(PackageErrorCode.MISSING_LAYERS_JSON, error.code)
        assertTrue(error.userMessage().contains("缺少图层配置文件 layers.json"))
    }

    @Test
    fun emptyFileIsRejected() {
        val file = File(tempDir, "empty.mbmpkg")
        ContractTestFixtures.writeFile(file, ByteArray(0))
        assertEquals(PackageErrorCode.EMPTY, invalid(file).code)
    }

    @Test
    fun nonZipIsRejected() {
        val file = File(tempDir, "not-zip.mbmpkg")
        ContractTestFixtures.writeText(file, "这不是 zip")
        assertEquals(PackageErrorCode.NOT_ZIP, invalid(file).code)
    }

    @Test
    fun layersJsonUnreadableIsRejected() {
        val file = zip(
            "bad-json.mbmpkg",
            mapOf(
                "layers.geodatabase" to byteArrayOf(1),
                "layers.json" to layersBytes("{"),
            ),
        )
        val error = invalid(file)
        assertEquals(PackageErrorCode.LAYERS_UNREADABLE, error.code)
        assertTrue(error.detail.orEmpty().contains("NOT_JSON"), "detail 应含内层错误码：${error.detail}")
    }

    @Test
    fun blankLayerNameIsRejected() {
        val file = zip(
            "blank-name.mbmpkg",
            mapOf(
                "layers.geodatabase" to byteArrayOf(1),
                "layers.json" to layersBytes(ContractTestFixtures.layersJson(ContractTestFixtures.layer("", "T1"))),
            ),
        )
        assertEquals(PackageErrorCode.BLANK_LAYER_NAME, invalid(file).code)
    }

    @Test
    fun duplicateLayerNameIsRejected() {
        val json = ContractTestFixtures.layersJson(
            ContractTestFixtures.layer("重名", "T1"),
            ContractTestFixtures.layer("重名", "T2"),
        )
        val file = zip(
            "duplicate.mbmpkg",
            mapOf("layers.geodatabase" to byteArrayOf(1), "layers.json" to layersBytes(json)),
        )
        val error = invalid(file)
        assertEquals(PackageErrorCode.DUPLICATE_LAYER_NAME, error.code)
        assertTrue(error.userMessage().contains("重名"), "文案里应带图层名：${error.userMessage()}")
    }

    @Test
    fun missingDataSourceIsRejected() {
        val file = zip(
            "missing-source.mbmpkg",
            mapOf("layers.json" to layersBytes(modernLayersJson())),
        )
        val error = invalid(file)
        assertEquals(PackageErrorCode.MISSING_DATA_SOURCE, error.code)
        assertEquals("A", error.layerName)
    }

    @Test
    fun unsafeEntryNameIsRejected() {
        val file = zip(
            "unsafe.mbmpkg",
            mapOf("../evil/layers.json" to layersBytes(modernLayersJson())),
        )
        val error = invalid(file)
        assertEquals(PackageErrorCode.UNSAFE_ENTRY, error.code)
        assertEquals("../evil/layers.json", error.entryName)
    }

    @Test
    fun nestedLayersJsonIsTreatedAsMissing() {
        val file = zip(
            "nested.mbmpkg",
            mapOf(
                "layers.geodatabase" to byteArrayOf(1),
                "x/layers.json" to layersBytes(modernLayersJson()),
            ),
        )
        assertEquals(PackageErrorCode.MISSING_LAYERS_JSON, invalid(file).code)
    }

    @Test
    fun legacyShapefilePackageIsAccepted() {
        val json = ContractTestFixtures.layersJson(ContractTestFixtures.layer("A", "A"))
        val file = zip(
            "legacy.mbmpkg",
            mapOf(
                "layers.json" to layersBytes(json),
                "A.shp" to byteArrayOf(1),
                "A.shx" to byteArrayOf(2),
                "A.dbf" to byteArrayOf(3),
            ),
        )
        val result = inspect(file)
        assertTrue(result is PackageInspectionResult.Valid)
        val contents = (result as PackageInspectionResult.Valid).contents
        assertFalse(contents.hasGeodatabase)
        assertEquals(setOf("A"), contents.shapefileBaseNames)
    }

    @Test
    fun inspectionDoesNotModifyPackage() {
        val file = zip(
            "untouched.mbmpkg",
            mapOf(
                "layers.geodatabase" to byteArrayOf(1, 2, 3),
                "layers.json" to layersBytes(modernLayersJson()),
            ),
        )
        val shaBefore = ContractTestFixtures.sha256(file)
        val modifiedBefore = file.lastModified()
        assertTrue(inspect(file) is PackageInspectionResult.Valid)
        assertEquals(shaBefore, ContractTestFixtures.sha256(file))
        assertEquals(modifiedBefore, file.lastModified())
    }
}
