package com.fshake.mapboard.domain.error

/**
 * 领域错误。
 *
 * 契约层只产出错误码与提示文案，用例与界面层只认这里的中性错误：
 * [code] 是稳定的机器可读标识（进日志），[detail] 给排查用，需要展示时由上层决定文案。
 *
 * A1 只定义类型与映射，不实现用例；A2 起各仓储把契约错误映射到这里。
 */
sealed interface DomainError {
    /** 稳定的错误标识，形如 config.corrupt，用于日志与后续统计。 */
    val code: String

    /** 补充说明，可为空。 */
    val detail: String?

    /** 图层配置损坏或无法解码。 */
    data class ConfigCorrupt(override val detail: String? = null) : DomainError {
        override val code: String get() = "config.corrupt"
    }

    /** 地图包非法；[userMessage] 是契约层给出的、可直接展示的中文文案。 */
    data class PackageInvalid(
        val userMessage: String,
        override val detail: String? = null,
    ) : DomainError {
        override val code: String get() = "package.invalid"
    }

    /** GPX 文件非法。 */
    data class GpxInvalid(override val detail: String? = null) : DomainError {
        override val code: String get() = "gpx.invalid"
    }

    /** 文件读写失败。 */
    data class Io(
        override val detail: String? = null,
        val cause: Throwable? = null,
    ) : DomainError {
        override val code: String get() = "io"
    }

    /** 未归类的错误，兜底用，正常不应出现。 */
    data class Unknown(
        override val detail: String? = null,
        val cause: Throwable? = null,
    ) : DomainError {
        override val code: String get() = "unknown"
    }
}
