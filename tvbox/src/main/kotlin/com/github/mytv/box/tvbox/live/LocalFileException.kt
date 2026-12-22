package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.TvBoxException

/** 本机直播列表读不了的原因；界面据此决定给出「去授权」还是「重新选文件」。 */
enum class LocalFileProblem {
    /** 路径写错了，或者文件真的不在。 */
    NOT_FOUND,
    /** 按路径直读被系统拒绝：Android 11 起缺「所有文件访问」，Android 9 及以下缺存储权限。 */
    DENIED,
    /** 系统文件选择器给的授权已失效，要重新选一次文件。 */
    REVOKED,

    /** 文件在也读得了，但内容读不出来（比如是个目录、读到一半断了）。 */
    UNREADABLE,
}

class LocalFileException(message: String, val problem: LocalFileProblem, cause: Throwable? = null) : TvBoxException(message, cause)
