package com.fshake.mapboard.domain

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * 应用内的调度器集合，由 Hilt 单例提供。
 *
 * A2 起的用例与仓储从这里取调度器，不再直接写 Dispatchers，测试时可以整体替换。
 */
data class AppDispatchers(
    val io: CoroutineDispatcher = Dispatchers.IO,
    val default: CoroutineDispatcher = Dispatchers.Default,
    val main: CoroutineDispatcher = Dispatchers.Main.immediate,
)
