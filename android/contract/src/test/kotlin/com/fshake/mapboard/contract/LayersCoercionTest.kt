package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 与 Newtonsoft 的隐式转换对齐：数字/布尔写成字符串、布尔写成 0/1 时都应能读。
 *
 * 桌面写出的类型是规范的，但手改或第三方工具写出的文件在桌面上能打开，
 * 安卓端不能因为类型不同就整份判损坏（复核第 1 轮问题 2）。
 */
class LayersCoercionTest {

    private fun project(text: String) = when (val result = LayersCodec.decode(text)) {
        is LayersDecodeResult.Success -> result.project
        is LayersDecodeResult.Failure -> throw AssertionError(
            "解码失败：${result.error.code} ${result.error.message}",
        )
    }

    @Test
    fun numericAndStringTokensAreCoercedLikeNewtonsoft() {
        val layer = project(
            """{"Layers":[{"Name":123,"LayerVisible":1,"Display":{"Opacity":"0.5"},"Interaction":{"CanSelect":"true"}}]}""",
        ).layers.single()

        assertEquals("123", layer.name)
        assertTrue(layer.layerVisible)
        assertEquals(0.5, layer.display.opacity, 0.0)
        assertTrue(layer.interaction.canSelect)
    }

    @Test
    fun nonNumericStringForNumberIsStillCorrupt() {
        val result = LayersCodec.decode("""{"Layers":[{"Display":{"Opacity":"abc"}}]}""")
        assertTrue(result is LayersDecodeResult.Failure)
    }
}
