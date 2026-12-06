package com.fshake.mapboard.domain.model

/**
 * 已落库操作的历史栈（撤销 / 重做）。
 *
 * 只管“栈的语义”，不执行任何 IO：真正的逆操作由 `:data` 拿命令去写库，
 * 写完再告诉这里“成功了”或“失败要放回去”。这样历史逻辑可以完全脱离设备单测。
 *
 * 两条容易踩的规则：
 * 1. **新操作清空重做栈**——否则“撤销、改一笔、再重做”会把中间那次改动覆盖掉。
 * 2. **撤销删除后要素换 OID**：删除被撤销时是用新要素加回来的，命令里的 `objectId`
 *    必须同步改掉，否则重做会去删一个已经不存在的对象（见 [rewriteRedoTop]）。
 */
class EditHistory(private val maxSize: Int = DEFAULT_MAX_SIZE) {

    private val undoStack = ArrayDeque<EditCommand>()
    private val redoStack = ArrayDeque<EditCommand>()

    val state: HistoryState
        get() = HistoryState(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            undoCount = undoStack.size,
            redoCount = redoStack.size,
        )

    /** 记录一次刚成功的写库操作。 */
    fun record(command: EditCommand) {
        undoStack.addLast(command)
        // 超上限丢最旧的：用户要的是“最近几十步”，不是完整审计
        while (undoStack.size > maxSize) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    /** 取出一条待撤销的命令（同时把它挪到重做栈）。没有可撤销的返回 null。 */
    fun takeUndo(): EditCommand? {
        val command = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(command)
        return command
    }

    /** 撤销执行失败：把命令放回撤销栈，栈的可用状态不能因为一次失败就乱掉。 */
    fun restoreUndo(command: EditCommand) {
        redoStack.removeLastOrNull()
        undoStack.addLast(command)
    }

    /** 取出一条待重做的命令（同时把它挪回撤销栈）。 */
    fun takeRedo(): EditCommand? {
        val command = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(command)
        return command
    }

    /** 重做执行失败：放回去。 */
    fun restoreRedo(command: EditCommand) {
        undoStack.removeLastOrNull()
        redoStack.addLast(command)
    }

    /**
     * 改写重做栈顶那条命令。
     *
     * 用途：撤销“删除”后要素以新 OID 回来，重做栈顶还是旧的 `DeleteFeature(旧OID)`，
     * 不改写的话重做会删错对象（或者删不到、静默失败）。
     */
    fun rewriteRedoTop(transform: (EditCommand) -> EditCommand) {
        val top = redoStack.removeLastOrNull() ?: return
        redoStack.addLast(transform(top))
    }

    /**
     * 改写撤销栈顶那条命令。
     *
     * 用途对称：重做“新建”后要素也是新 OID，再撤销时要删的是这一条。
     */
    fun rewriteUndoTop(transform: (EditCommand) -> EditCommand) {
        val top = undoStack.removeLastOrNull() ?: return
        undoStack.addLast(transform(top))
    }

    /** 换工程、重新导入时调用：历史里的 OID 已经没有意义了。 */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        /** 上限 20 步：够野外“画错一笔、删错一条”来回折腾，又不至于占太多内存。 */
        const val DEFAULT_MAX_SIZE: Int = 20
    }
}
