package com.fshake.mapboard.contract

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 契约测试的公共夹具：读 classpath 上的 golden 资源、在临时目录现造 zip、内联小 JSON 与 GPX。
 *
 * golden 夹具（layers-25.json / layers-27.json / expectations.json）是只读资产，
 * 这里只读不写。
 */
object ContractTestFixtures {

    /** 读 `src/test/resources/golden/<name>` 的原始字节。 */
    fun resourceBytes(name: String): ByteArray {
        val stream = ContractTestFixtures::class.java.classLoader?.getResourceAsStream("golden/$name")
            ?: error("classpath 里找不到 golden/$name")
        return stream.use { it.readBytes() }
    }

    /** 解析 expectations.json。 */
    fun expectations(): JsonObject =
        ContractJson.parseToJsonElement(String(resourceBytes("expectations.json"), Charsets.UTF_8)).jsonObject

    /** 取 `fixtures[]` 里指定文件的那一条期望值。 */
    fun fixtureExpectation(fileName: String): JsonObject {
        val fixtures = expectations()["fixtures"]?.jsonArray
            ?: error("expectations.json 缺少 fixtures")
        return fixtures.map { it.jsonObject }
            .firstOrNull { it["file"]?.jsonPrimitive?.content == fileName }
            ?: error("expectations.json 里没有 $fileName 的期望值")
    }

    /** 取 `colorCases[]` 里某个输入串的期望 ARGB（八位十六进制）。 */
    fun colorCase(input: String): String {
        val cases = expectations()["colorCases"]?.jsonArray
            ?: error("expectations.json 缺少 colorCases")
        return cases.map { it.jsonObject }
            .firstOrNull { it["input"]?.jsonPrimitive?.content == input }
            ?.get("argb")?.jsonPrimitive?.content
            ?: error("expectations.json 里没有颜色用例：$input")
    }

    /** 在临时目录写一个文件。 */
    fun writeFile(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    fun writeText(file: File, text: String) = writeFile(file, text.toByteArray(Charsets.UTF_8))

    /** 用 `ZipOutputStream` 现造一个 zip；[entries] 的 value 是条目字节。 */
    fun writeZip(file: File, entries: Map<String, ByteArray>) {
        file.parentFile?.mkdirs()
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    /** 拼一份只有一个图层数组的 layers.json。 */
    fun layersJson(vararg layers: String, selectedIndex: Int = 0): String =
        "{\"SelectedIndex\":$selectedIndex,\"Layers\":[${layers.joinToString(",")}]}"

    /** 拼一个图层对象。 */
    fun layer(name: String?, sourceName: String? = null, extra: String = ""): String {
        val parts = mutableListOf<String>()
        if (name != null) {
            parts += "\"Name\":\"$name\""
        }
        if (sourceName != null) {
            parts += "\"SourceName\":\"$sourceName\""
        }
        if (extra.isNotEmpty()) {
            parts += extra
        }
        return "{${parts.joinToString(",")}}"
    }

    /** 一份与 contract-spec §4.2 结构相同的两段三点 GPX。 */
    fun gpxSample(): String = """
        <?xml version="1.0" encoding="utf-8" standalone="no"?>
        <gpx version="1.1" creator="地图画板">
        	<metadata>
        		<name>20260601轨迹</name>
        		<time>2026-06-01T06:35:48.544Z</time>
        		<extensions>
        			<distance>16912.33</distance>
        			<duration>00:24:58.0420000</duration>
        		</extensions>
        	</metadata>
        	<trk>
        		<name>测试轨迹</name>
        		<desc></desc>
        		<trkseg>
        			<trkpt lon="121.54747909" lat="29.89434757">
        				<ele>72.61138916015625</ele>
        				<time>2026-06-01T06:35:48.958Z</time>
        				<extensions>
        					<Accuracy>11.267751693725586</Accuracy>
        					<Speed>1.8200000524520874</Speed>
        				</extensions>
        			</trkpt>
        			<trkpt lon="121.54747910" lat="29.89434758">
        				<ele>72.6</ele>
        			</trkpt>
        		</trkseg>
        		<trkseg>
        			<trkpt lon="121.54747911" lat="29.89434759">
        				<ele>72.7</ele>
        			</trkpt>
        		</trkseg>
        	</trk>
        </gpx>
    """.trimIndent()

    /** 计算文件 SHA-256（小写十六进制）。 */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) {
                    break
                }
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
