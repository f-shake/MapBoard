package com.fshake.mapboard.contract.export

/**
 * 属性表导出为 CSV。
 *
 * 规则按“桌面 Excel 打开不乱码、不串列”这两条硬要求定：
 * - 写 UTF-8 BOM：没有 BOM 时 Excel 会按本地代码页解码，中文全成乱码；
 * - 字段名与值都做引号转义：值里有逗号、引号、换行时不转义就会串列；
 * - 行尾用 CRLF：Excel 与记事本都认，LF 在旧版 Excel 里会把整表挤成一行。
 *
 * 不做的事：不推断列顺序、不格式化数字——调用方给什么字符串就写什么，
 * 格式化口径（日期、保留几位小数）属于 `AttributeValueFormatter`，不在这里重复。
 */
object AttributeCsvWriter {

    /** 表头 + 每一行；行内列数不齐时按最短对齐，多余的列丢弃（CSV 没有“空列占位”的概念）。 */
    fun write(columns: List<String>, rows: List<List<String>>): String = buildString {
        append('\uFEFF')
        // 显式 "`r`n"：`appendLine()` 固定追 '\n'，那样导出的 CSV 在旧版 Excel 里会挤成一行
        append(columns.joinToString(",") { escape(it) })
        append(CRLF)
        rows.forEach { row ->
            val cells = List(columns.size) { index -> row.getOrElse(index) { "" } }
            append(cells.joinToString(",") { escape(it) })
            append(CRLF)
        }
    }

    /** 表头行（不带行尾）：分块写盘时由调用方决定什么时候换行。 */
    fun header(columns: List<String>): String =
        BOM + columns.joinToString(",") { escape(it) } + CRLF

    /** 一行数据（已按列数补齐/截断），带行尾。 */
    fun row(row: List<String>, columnCount: Int): String {
        val cells = List(columnCount) { index -> row.getOrElse(index) { "" } }
        return cells.joinToString(",") { escape(it) } + CRLF
    }

    private const val BOM = "\uFEFF"

    /** Excel 与记事本都认的行尾；旧版 Excel 遇到纯 LF 会把整表当成一行。 */
    private const val CRLF = "\r\n"

    /** 只有必要时才加引号：全加会让文件可读性变差，不加则出错。 */
    private fun escape(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuote) {
            return value
        }
        return "\"" + value.replace("\"", "\"\"") + "\""
    }
}


