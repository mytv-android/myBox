package com.github.mytv.box.conflux

/**
 * 扩展与宿主之间的错误（协议 · 运行时 · 错误）。脚本 throw ExtensionError 时原样带出 code / retryable；
 * 普通 Error 统一映射成 internal。
 */
class ConfluxException(
    val code: String,
    override val message: String,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause) {

    val invalidParams: Boolean get() = code == "invalid_params"

    override fun toString(): String = "$code: $message"

    companion object {
        fun invalid(message: String) = ConfluxException("invalid_params", message, false)
        fun internal(message: String, cause: Throwable? = null) = ConfluxException("internal", message, false, cause)
        fun unavailable(message: String, cause: Throwable? = null) = ConfluxException("unavailable", message, true, cause)
        fun notFound(message: String) = ConfluxException("not_found", message, false)

        /** 运行时把 JS 异常对象转成扩展错误；不认识的错误按 internal。 */
        fun fromJs(code: String?, message: String?, retryable: Boolean?): ConfluxException {
            val normalized = when (code) {
                "invalid_params", "not_found", "rate_limited", "unavailable", "internal" -> code
                else -> "internal"
            }
            val fallback = when (normalized) {
                "invalid_params" -> "扩展参数无效"
                "not_found" -> "扩展没有找到数据"
                "rate_limited" -> "扩展请求过于频繁"
                "unavailable" -> "扩展上游暂时不可用"
                else -> "扩展脚本出错"
            }
            return ConfluxException(normalized, message?.takeIf { it.isNotBlank() } ?: fallback, retryable == true)
        }
    }
}
