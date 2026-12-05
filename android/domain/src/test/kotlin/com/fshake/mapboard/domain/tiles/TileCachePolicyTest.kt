package com.fshake.mapboard.domain.tiles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 缓存驱逐：最旧的先删、不超限不动、上限为 0 时全删。
 */
class TileCachePolicyTest {

    private fun tile(name: String, size: Long, age: Long) = CachedTile("tiles/$name", size, age)

    @Test
    fun underLimitEvictsNothing() {
        val tiles = listOf(tile("a", 10, 1), tile("b", 10, 2))

        assertTrue(TileCachePolicy.evictedPaths(tiles, limitBytes = 100).isEmpty())
    }

    @Test
    fun overLimitEvictsOldestFirst() {
        val tiles = listOf(tile("old", 60, 1), tile("mid", 60, 2), tile("new", 60, 3))

        assertEquals(
            listOf("tiles/old", "tiles/mid"),
            TileCachePolicy.evictedPaths(tiles, limitBytes = 100),
        )
    }

    @Test
    fun zeroLimitEvictsEverything() {
        val tiles = listOf(tile("a", 10, 1), tile("b", 10, 2))

        assertEquals(listOf("tiles/a", "tiles/b"), TileCachePolicy.evictedPaths(tiles, limitBytes = 0))
    }

    @Test
    fun singleFileLargerThanLimitIsEvicted() {
        val tiles = listOf(tile("huge", 500, 1))

        assertEquals(listOf("tiles/huge"), TileCachePolicy.evictedPaths(tiles, limitBytes = 100))
    }

    @Test
    fun emptyListIsNoop() {
        assertTrue(TileCachePolicy.evictedPaths(emptyList(), limitBytes = 10).isEmpty())
    }
}
