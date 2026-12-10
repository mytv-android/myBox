package com.github.mytv.box.media

import java.io.IOException

/** 错误分类：界面据此给出「下一步」（重新登录、检查地址、输入目录密码……），不用解析文案。 */
enum class MediaErrorKind {
    /** 地址不通、设备不在线、DNS 失败。 */
    Network,

    /** 连接或读取超时。 */
    Timeout,

    /** 401 / 用户名或密码错误 / 令牌失效。 */
    Unauthorized,

    /** 403 / 没有读取权限。 */
    Forbidden,

    /** 404 / 共享名、路径不存在。 */
    NotFound,

    /** AList 目录需要密码。 */
    PasswordRequired,

    /** 服务端 5xx 或业务错误码。 */
    Server,

    /** 响应格式不对、无法解析。 */
    Protocol,

    /** 响应超过资源上限（§4.9.2）。 */
    TooLarge,

    /** 对方不支持（如只开了 SMB1、没开快速连接）。 */
    Unsupported,

    /** 被限流（429），[MediaException.retryAfterMillis] 给出建议等待时间。 */
    RateLimited,

    Other,
}

/**
 * 媒体库协议层统一抛出的异常；[message] 是可以直接给用户看的中文短句。
 * 继承 [IOException]，调用方按网络错误统一处理即可。
 */
class MediaException(
    message: String,
    val kind: MediaErrorKind = MediaErrorKind.Other,
    /** HTTP 状态码（有的话）。 */
    val httpCode: Int? = null,
    cause: Throwable? = null,
    /** [MediaErrorKind.RateLimited] 时建议的等待毫秒数。 */
    val retryAfterMillis: Long? = null,
) : IOException(message, cause)
