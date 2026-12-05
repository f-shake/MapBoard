package com.fshake.mapboard.domain.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * provider 选择：D91 的口径是“能用的全注册”，只有“一个都没有”“有但全关掉”才报错。
 */
class ProviderPlanTest {

    @Test
    fun registersEveryPresentProvider() {
        val result = ProviderPlan.plan(setOf("fused", "gps", "network")) { true }

        assertEquals(ProviderPlanResult.Register(listOf("fused", "gps", "network")), result)
    }

    @Test
    fun keepsProviderThatIsPresentButDisabled() {
        val result = ProviderPlan.plan(setOf("fused", "gps", "network")) { it != "gps" }

        assertEquals(ProviderPlanResult.Register(listOf("fused", "gps", "network")), result)
    }

    @Test
    fun noProviderWhenNothingIsPresent() {
        assertEquals(ProviderPlanResult.NoProvider, ProviderPlan.plan(emptySet()) { true })
    }

    @Test
    fun allDisabledWhenPresentButNoneEnabled() {
        assertEquals(ProviderPlanResult.AllDisabled, ProviderPlan.plan(setOf("gps", "network")) { false })
    }

    @Test
    fun passiveProviderIsIgnored() {
        val result = ProviderPlan.plan(setOf("gps", "passive")) { true }

        assertEquals(ProviderPlanResult.Register(listOf("gps")), result)
    }

    @Test
    fun orderFollowsPreferenceNotInputOrder() {
        val result = ProviderPlan.plan(setOf("network", "gps")) { true }

        assertEquals(ProviderPlanResult.Register(listOf("gps", "network")), result)
    }

    @Test
    fun unknownProviderIsRegisteredAfterKnownOnes() {
        // 厂商自建 provider 与系统测试注入 provider 都走这一条：认得的三路在前，
        // 其余按名字排在后面，保证“一个都不认识”时仍然有点可用。
        val result = ProviderPlan.plan(setOf("test_gps", "gps", "vendor_fused")) { true }

        assertEquals(
            ProviderPlanResult.Register(listOf("gps", "test_gps", "vendor_fused")),
            result,
        )
    }

    @Test
    fun onlyUnknownProvidersStillRegister() {
        val result = ProviderPlan.plan(setOf("test_gps")) { true }

        assertEquals(ProviderPlanResult.Register(listOf("test_gps")), result)
    }
}
