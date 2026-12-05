package com.fshake.mapboard.domain.tiles

/**
 * 缓存里的一个瓦片文件。
 *
 * [lastModifiedMillis] 用作 LRU 的排序键：读命中时会把文件时间戳刷新，
 * 所以“最久没被用过”的文件时间戳最小。
 */
data class CachedTile(
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
)

/**
 * 文件 LRU 的纯策略：给一份文件清单，算出该删哪些。
 *
 * 单独拆出来是为了能在 JVM 里断言“超限时删最旧的、不删刚用过的”，
 * 而不是在设备上靠观感猜。
 */
object TileCachePolicy {

    fun evictedPaths(tiles: List<CachedTile>, limitBytes: Long): List<String> {
        if (tiles.isEmpty()) {
            return emptyList()
        }
        val oldestFirst = tiles.sortedBy { it.lastModifiedMillis }
        if (limitBytes <= 0L) {
            return oldestFirst.map { it.path }
        }
        var total = tiles.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        if (total <= limitBytes) {
            return emptyList()
        }
        val evicted = ArrayList<String>()
        for (tile in oldestFirst) {
            if (total <= limitBytes) {
                break
            }
            evicted += tile.path
            total -= tile.sizeBytes.coerceAtLeast(0L)
        }
        return evicted
    }
}
