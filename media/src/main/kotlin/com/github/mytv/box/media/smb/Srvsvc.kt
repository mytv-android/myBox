package com.github.mytv.box.media.smb

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** NetrShareEnum 返回的一项。 */
internal data class RawShare(val name: String, val type: Long, val remark: String)

/**
 * 最小的 MS-SRVS `NetrShareEnum`（opnum 15，level 1）客户端：在 `IPC$` 的 `srvsvc` 命名管道上
 * 走 DCE/RPC 面向连接协议（C706 第 12 章）+ NDR 编码。只为「列出共享」这一件事，
 * 不引入 smbj-rpc（它依赖 Guava / commons-io / commons-lang3，且按旧版 smbj 编译）。
 *
 * 按 C706 / MS-RPCE / MS-SRVS 规范自行实现，未移植第三方代码。
 */
internal object Srvsvc {
    private const val PTYPE_REQUEST = 0
    private const val PTYPE_RESPONSE = 2
    private const val PTYPE_FAULT = 3
    private const val PTYPE_BIND = 11
    private const val PTYPE_BIND_ACK = 12
    private const val PTYPE_BIND_NAK = 13
    private const val PFC_FIRST_LAST = 0x03
    private const val PFC_LAST_FRAG = 0x02
    private const val MAX_FRAG = 4280
    private const val OPNUM_NETR_SHARE_ENUM = 15

    private val SRVSVC_UUID = uuid("4b324fc8-1670-01d3-1278-5a47bf6ee188")
    private val NDR_UUID = uuid("8a885d04-1ceb-11c9-9fe8-08002b104860")

    /** DCE 的 UUID 线上格式：前三段小端，后两段按字节原样。 */
    private fun uuid(text: String): ByteArray {
        val p = text.split('-')
        val buf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(p[0].toLong(16).toInt())
        buf.putShort(p[1].toInt(16).toShort())
        buf.putShort(p[2].toInt(16).toShort())
        (p[3] + p[4]).chunked(2).forEach { buf.put(it.toInt(16).toByte()) }
        return buf.array()
    }

    private fun header(buf: ByteBuffer, ptype: Int, fragLength: Int, callId: Int) {
        buf.put(5).put(0).put(ptype.toByte()).put(PFC_FIRST_LAST.toByte())
        buf.put(0x10).put(0).put(0).put(0) // drep：小端、ASCII、IEEE 浮点
        buf.putShort(fragLength.toShort())
        buf.putShort(0) // auth_length
        buf.putInt(callId)
    }

    fun bindPdu(callId: Int = 1): ByteArray {
        val buf = ByteBuffer.allocate(72).order(ByteOrder.LITTLE_ENDIAN)
        header(buf, PTYPE_BIND, 72, callId)
        buf.putShort(MAX_FRAG.toShort()).putShort(MAX_FRAG.toShort())
        buf.putInt(0) // assoc_group_id
        buf.put(1).put(0).putShort(0) // 1 个表示上下文
        buf.putShort(0) // context id
        buf.put(1).put(0) // 1 个传输语法
        buf.put(SRVSVC_UUID).putShort(3).putShort(0) // srvsvc v3.0
        buf.put(NDR_UUID).putInt(2) // NDR v2
        return buf.array()
    }

    /** NetrShareEnum(ServerName = "", Level = 1, PreferedMaximumLength = 0xFFFFFFFF, ResumeHandle = 0) 的 NDR 参数。 */
    fun shareEnumStub(): ByteArray {
        val buf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        // [in, string, unique] ServerName：只有结尾 NUL 的空串
        buf.putInt(0x00020000).putInt(1).putInt(0).putInt(1).putShort(0).putShort(0)
        // [in, out] SHARE_ENUM_STRUCT：Level、联合体判别值、指向 SHARE_INFO_1_CONTAINER 的指针
        buf.putInt(1).putInt(1).putInt(0x00020004)
        // 延迟的指针目标：EntriesRead = 0、Buffer = NULL
        buf.putInt(0).putInt(0)
        buf.putInt(-1) // PreferedMaximumLength
        buf.putInt(0x00020008).putInt(0) // [in, out, unique] ResumeHandle → 0
        return buf.array().copyOf(buf.position())
    }

    fun requestPdu(stub: ByteArray, callId: Int = 2, opnum: Int = OPNUM_NETR_SHARE_ENUM): ByteArray {
        val buf = ByteBuffer.allocate(24 + stub.size).order(ByteOrder.LITTLE_ENDIAN)
        header(buf, PTYPE_REQUEST, 24 + stub.size, callId)
        buf.putInt(stub.size) // alloc_hint
        buf.putShort(0) // context id
        buf.putShort(opnum.toShort())
        buf.put(stub)
        return buf.array()
    }

    fun checkBindAck(pdu: ByteArray) {
        if (pdu.size < 16) throw MediaException("列共享失败：RPC 绑定无响应", MediaErrorKind.Protocol)
        when (pdu[2].toInt()) {
            PTYPE_BIND_ACK -> {}
            PTYPE_BIND_NAK -> throw MediaException("列共享失败：服务器拒绝 srvsvc 绑定", MediaErrorKind.Unsupported)
            else -> throw MediaException("列共享失败：RPC 绑定响应异常", MediaErrorKind.Protocol)
        }
    }

    /**
     * 把一个或多个响应分片（可能跨多次管道读取）拼成完整的 NDR 参数。
     * [first] 是 transact 的返回，[readMore] 从管道继续读，返回读到的字节数。
     */
    fun assembleResponse(first: ByteArray, readMore: (ByteArray) -> Int): ByteArray {
        var data = first
        var pos = 0
        val stub = ByteArrayOutputStream()
        fun ensure(n: Int) {
            while (data.size < pos + n) {
                val tmp = ByteArray(MAX_FRAG * 2)
                val read = readMore(tmp)
                if (read <= 0) throw MediaException("列共享失败：RPC 响应不完整", MediaErrorKind.Protocol)
                data += tmp.copyOf(read)
            }
        }
        while (true) {
            ensure(16)
            val ptype = data[pos + 2].toInt()
            val flags = data[pos + 3].toInt()
            val fragLength = (data[pos + 8].toInt() and 0xFF) or ((data[pos + 9].toInt() and 0xFF) shl 8)
            val authLength = (data[pos + 10].toInt() and 0xFF) or ((data[pos + 11].toInt() and 0xFF) shl 8)
            if (fragLength < 24) throw MediaException("列共享失败：RPC 分片长度异常", MediaErrorKind.Protocol)
            ensure(fragLength)
            if (ptype == PTYPE_FAULT) {
                val status = ByteBuffer.wrap(data, pos + 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                throw MediaException("列共享失败：RPC 错误 0x%08x".format(status), if (status == 5) MediaErrorKind.Forbidden else MediaErrorKind.Protocol)
            }
            if (ptype != PTYPE_RESPONSE) throw MediaException("列共享失败：RPC 响应类型 $ptype", MediaErrorKind.Protocol)
            val authTrailer = if (authLength > 0) authLength + 8 else 0
            stub.write(data, pos + 24, fragLength - 24 - authTrailer)
            pos += fragLength
            if (flags and PFC_LAST_FRAG != 0) break
        }
        return stub.toByteArray()
    }

    /** 解析 NetrShareEnum 的输出参数（level 1）。 */
    fun parseShareEnum(stub: ByteArray): List<RawShare> {
        val r = NdrReader(stub)
        val level = r.u32()
        r.u32() // 联合体判别值
        if (level != 1L) throw MediaException("列共享失败：不支持的返回级别 $level", MediaErrorKind.Protocol)
        val containerPtr = r.u32()
        val shares = mutableListOf<RawShare>()
        if (containerPtr != 0L) {
            val entriesRead = r.u32().toInt()
            val bufferPtr = r.u32()
            if (bufferPtr != 0L && entriesRead > 0) {
                val maxCount = r.u32().toInt()
                if (maxCount < entriesRead || entriesRead > 100_000) throw MediaException("列共享失败：共享数量异常", MediaErrorKind.Protocol)
                val fixed = (0 until entriesRead).map { Triple(r.u32(), r.u32(), r.u32()) }
                for ((namePtr, type, remarkPtr) in fixed) {
                    val name = if (namePtr != 0L) r.string() else ""
                    val remark = if (remarkPtr != 0L) r.string() else ""
                    shares += RawShare(name, type, remark)
                }
            }
        }
        r.u32() // TotalEntries
        if (r.u32() != 0L) r.u32() // ResumeHandle
        val status = r.u32()
        if (status != 0L && status != 234L) { // 234 = ERROR_MORE_DATA，已拿到的照样用
            throw MediaException("列共享失败：错误码 $status", if (status == 5L) MediaErrorKind.Forbidden else MediaErrorKind.Server)
        }
        return shares
    }

    private class NdrReader(private val bytes: ByteArray) {
        private var pos = 0

        private fun align(n: Int) {
            val rem = pos % n
            if (rem != 0) pos += n - rem
        }

        fun u32(): Long {
            align(4)
            if (pos + 4 > bytes.size) throw MediaException("列共享失败：RPC 数据截断", MediaErrorKind.Protocol)
            val v = ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            pos += 4
            return v
        }

        /** 一致且可变的 UTF-16 字符串（conformant varying）：max_count、offset、actual_count、字符。 */
        fun string(): String {
            u32() // max_count
            val offset = u32().toInt()
            val actual = u32().toInt()
            if (actual < 0 || offset < 0 || pos + (offset + actual) * 2 > bytes.size) {
                throw MediaException("列共享失败：RPC 字符串截断", MediaErrorKind.Protocol)
            }
            pos += offset * 2
            val text = String(bytes, pos, actual * 2, Charsets.UTF_16LE)
            pos += actual * 2
            return text.trimEnd('\u0000')
        }
    }
}
