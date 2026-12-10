package com.github.mytv.box.media.smb

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SmbProtocolTest {

    // ------------------------------------------------------------------ 地址解析

    @Test
    fun parseLocations() {
        val full = SmbLocation.parse("smb://WORKGROUP;alice:p%40ss@192.168.1.10:4455/影视/电影/2025")!!
        assertEquals("192.168.1.10", full.host)
        assertEquals(4455, full.port)
        assertEquals("影视", full.share)
        assertEquals("电影/2025", full.path.trim('/'))
        assertEquals("alice", full.username)
        assertEquals("p@ss", full.password)
        assertEquals("WORKGROUP", full.domain)
        assertFalse(full.isGuest)
        // 展示地址不含凭据
        assertEquals("smb://192.168.1.10:4455/影视/电影/2025", full.displayUrl())
        assertFalse(full.toString().contains("p@ss"))

        val unc = SmbLocation.parse("""\\nas\share\sub""")!!
        assertEquals("nas", unc.host)
        assertEquals("share", unc.share)
        assertEquals(445, unc.port)
        assertTrue(unc.isGuest)

        val hostOnly = SmbLocation.parse("192.168.1.2")!!
        assertEquals("", hostOnly.share)
        assertEquals("smb://192.168.1.2", hostOnly.displayUrl())

        assertNull(SmbLocation.parse("http://example.com/x"))
        assertNull(SmbLocation.parse("  "))
    }

    // ------------------------------------------------------------------ SRVSVC（MS-SRVS NetrShareEnum）

    @Test
    fun bindAndRequestPdus() {
        val bind = Srvsvc.bindPdu()
        assertEquals(72, bind.size)
        assertEquals(5, bind[0].toInt()) // rpc_vers
        assertEquals(11, bind[2].toInt()) // bind
        assertEquals(72, le16(bind, 8))
        val stub = Srvsvc.shareEnumStub()
        val req = Srvsvc.requestPdu(stub)
        assertEquals(0, req[2].toInt()) // request
        assertEquals(24 + stub.size, le16(req, 8))
        assertEquals(15, le16(req, 22)) // opnum NetrShareEnum
        // ServerName 指针非空，Level = 1
        assertEquals(1, ByteBuffer.wrap(stub, 20, 4).order(ByteOrder.LITTLE_ENDIAN).int)
    }

    @Test
    fun bindAckAndNak() {
        val ack = ByteArray(24).also { it[2] = 12 }
        Srvsvc.checkBindAck(ack)
        val nak = ByteArray(24).also { it[2] = 13 }
        try {
            Srvsvc.checkBindAck(nak)
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Unsupported, e.kind)
        }
    }

    @Test
    fun parseShareEnumAcrossFragments() {
        val stub = shareEnumResponse(listOf(Triple("影视", 0L, "家庭影音"), Triple("IPC$", 0x80000003L, "IPC Service"), Triple("C$", 0x80000000L, "")))
        // 拆成两个分片，第二个分片在 readMore 里才拿到
        val half = stub.size / 2
        val frag1 = responsePdu(stub.copyOfRange(0, half), last = false)
        val frag2 = responsePdu(stub.copyOfRange(half, stub.size), last = true)
        var served = false
        val assembled = Srvsvc.assembleResponse(frag1) { buf ->
            if (served) {
                -1
            } else {
                served = true
                frag2.copyInto(buf)
                frag2.size
            }
        }
        val shares = Srvsvc.parseShareEnum(assembled)
        assertEquals(listOf("影视", "IPC$", "C$"), shares.map { it.name })
        assertEquals("家庭影音", shares[0].remark)
        assertEquals(0x80000003L, shares[1].type)
    }

    @Test
    fun accessDeniedFromServer() {
        val stub = shareEnumResponse(emptyList(), status = 5)
        try {
            Srvsvc.parseShareEnum(stub)
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Forbidden, e.kind)
        }
    }

    @Test
    fun rpcFault() {
        val fault = ByteArray(32)
        fault[0] = 5
        fault[2] = 3
        fault[3] = 3
        fault[8] = 32
        ByteBuffer.wrap(fault, 24, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(5)
        try {
            Srvsvc.assembleResponse(fault) { -1 }
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Forbidden, e.kind)
        }
    }

    // ------------------------------------------------------------------ NDR 编码（测试里自己写一份服务端响应）

    private fun le16(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

    private class Ndr {
        val out = ByteArrayOutputStream()
        fun align() {
            while (out.size() % 4 != 0) out.write(0)
        }
        fun u32(v: Long) {
            align()
            val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()
            out.write(b)
        }
        fun str(s: String) {
            val chars = (s + "\u0000").toByteArray(Charsets.UTF_16LE)
            val count = chars.size / 2L
            u32(count)
            u32(0)
            u32(count)
            out.write(chars)
        }
    }

    private fun shareEnumResponse(shares: List<Triple<String, Long, String>>, status: Long = 0): ByteArray {
        val w = Ndr()
        w.u32(1) // Level
        w.u32(1) // 判别值
        w.u32(0x00020000) // 容器指针
        w.u32(shares.size.toLong()) // EntriesRead
        if (shares.isEmpty()) {
            w.u32(0) // Buffer = NULL
        } else {
            w.u32(0x00020004)
            w.u32(shares.size.toLong()) // max_count
            var ref = 0x00020008L
            for ((_, type, _) in shares) {
                w.u32(ref++)
                w.u32(type)
                w.u32(ref++)
            }
            for ((name, _, remark) in shares) {
                w.str(name)
                w.str(remark)
            }
        }
        w.u32(shares.size.toLong()) // TotalEntries
        w.u32(0x00020100) // ResumeHandle 指针
        w.u32(0)
        w.u32(status)
        return w.out.toByteArray()
    }

    private fun responsePdu(stub: ByteArray, last: Boolean): ByteArray {
        val buf = ByteBuffer.allocate(24 + stub.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(5).put(0).put(2).put((if (last) 0x02 else 0x00).toByte())
        buf.put(0x10).put(0).put(0).put(0)
        buf.putShort((24 + stub.size).toShort()).putShort(0).putInt(2)
        buf.putInt(stub.size).putShort(0).put(0).put(0)
        buf.put(stub)
        return buf.array()
    }

    @Test
    fun closedShareIsReconnectable() {
        assertTrue(SmbConnector.isConnectionError(com.hierynomus.smbj.common.SMBRuntimeException("DiskShare has already been closed")))
        assertTrue(SmbConnector.isConnectionError(RuntimeException("wrapped", com.hierynomus.smbj.common.SMBRuntimeException("Session has already been closed"))))
        assertFalse(SmbConnector.isConnectionError(com.hierynomus.smbj.common.SMBRuntimeException("something else")))
        assertFalse(SmbConnector.isConnectionError(MediaException("没有权限", MediaErrorKind.Unauthorized)))
    }
}
