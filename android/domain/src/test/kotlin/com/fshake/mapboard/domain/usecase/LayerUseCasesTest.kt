package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ProjectState
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 图层用例：可见性、组切换、缩放委派。
 */
class LayerUseCasesTest {

    private val map = FakeMapRepository()

    private fun state(vararg entries: Pair<String, Boolean>) = ProjectState(
        packageName = "pack",
        layers = entries.map { (id, visible) -> testEntry(id, visible) },
        source = com.fshake.mapboard.domain.model.ProjectSource.Restored,
    )

    @Test
    fun setVisibilityUpdatesStateAndMap() {
        val useCase = SetLayerVisibilityUseCase(map)
        val before = state("A" to true, "B" to true)

        val after = useCase.run(before, LayerId("A"), false)

        assertFalse(after.layers.first { it.id == LayerId("A") }.visible)
        assertEquals(listOf("A" to false), map.visibleCalls)
    }

    @Test
    fun unknownLayerIsIgnored() {
        val useCase = SetLayerVisibilityUseCase(map)
        val before = state("A" to true)

        val after = useCase.run(before, LayerId("不存在"), false)

        assertEquals(before, after)
        assertTrue(map.visibleCalls.isEmpty())
    }

    @Test
    fun groupToggleHidesEverythingWhenAllVisible() {
        val useCase = SetGroupVisibilityUseCase(map)
        val before = state("A" to true, "B" to true)

        val after = useCase.run(before, "（无）")

        assertTrue(after.layers.none { it.visible })
        assertEquals(2, map.visibleCalls.size)
        assertTrue(map.visibleCalls.all { !it.second })
    }

    @Test
    fun groupToggleShowsEverythingWhenMixed() {
        val useCase = SetGroupVisibilityUseCase(map)
        val before = state("A" to true, "B" to false)

        val after = useCase.run(before, "（无）")

        assertTrue(after.layers.all { it.visible })
    }

    @Test
    fun zoomDelegatesNullToVisibleLayers() = runBlocking {
        val useCase = ZoomToLayersUseCase(map)

        assertTrue(useCase.run(null))
        assertEquals(1, map.zoomVisibleCalls)
    }

    @Test
    fun zoomDelegatesLayerId() = runBlocking {
        val useCase = ZoomToLayersUseCase(map)

        assertTrue(useCase.run(LayerId("A")))
        assertEquals(listOf("A"), map.zoomLayerCalls)
    }
}
