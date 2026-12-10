package com.github.mytv.box.media.emby

import com.github.mytv.box.media.TestHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 对公开的 demo.jellyfin.org 跑一遍完整流程。不在默认测试里：
 * `./gradlew :media:test --tests '*JellyfinLiveSmokeTest' -Pmedia.liveSmoke=true`
 */
class JellyfinLiveSmokeTest {

    @Test
    fun demoServerEndToEnd() = runBlocking {
        assumeTrue("需要 -Pmedia.liveSmoke=true", System.getProperty("media.liveSmoke") == "true")
        val http = TestHttp.client.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()
        val identity = ClientIdentity(version = "0.1.0", deviceId = "mybox-smoke-" + UUID.randomUUID().toString().take(8), deviceName = "myBox 冒烟测试")
        val connector = EmbyConnector(http, identity)

        val server = connector.probe("https://demo.jellyfin.org/stable")
        println("服务器：${server.name} ${server.kind} ${server.version} modern=${server.usesModernJellyfinApi}")
        assertEquals(ServerKind.Jellyfin, server.kind)
        println("快速连接：${connector.isQuickConnectEnabled(server)}")
        println("公开用户：${connector.publicUsers(server).map { it.name }}")

        val session = connector.login(server, "demo", "")
        val client = EmbyClient(session, identity, http)
        try {
            val views = client.userViews()
            println("媒体库：${views.map { "${it.name}(${it.collectionType})" }}")
            assertTrue(views.isNotEmpty())
            val movies = views.firstOrNull { it.collectionType == "movies" }
            val page = client.items(
                EmbyItemQuery(parentId = movies?.id, includeItemTypes = listOf(EmbyItemTypes.MOVIE), sortBy = listOf(EmbySortBy.DATE_CREATED), sortOrder = SortOrder.Descending, limit = 5),
            )
            println("电影 ${page.totalRecordCount} 部，前 5：${page.items.map { it.name }}")
            val movie = page.items.first()
            val detail = client.item(movie.id)
            println("详情：${detail.name} (${detail.productionYear}) 类型=${detail.genres} 演员=${detail.people.take(3).map { it.name }} tmdb=${detail.providerId("Tmdb")}")
            println("继续观看 ${client.resume().size}，最近添加 ${client.latest(movies?.id).size}，下一集 ${client.nextUp().size}")
            println("搜索 'the'：${client.search("the", limit = 3).map { it.name }}")

            val info = client.playbackInfo(PlaybackRequest(movie.id))
            println("版本：${info.versions.map { "${it.label} → ${it.playMethod}" }}")
            val stream = client.resolve(info)
            println("播放：${stream.playMethod} ${stream.mimeType} ${stream.url.replace(session.accessToken, "<token>")}")
            println("音轨 ${stream.audioTracks.map { it.title }}，字幕 ${stream.subtitles.map { "${it.title}/${it.delivery}" }}")

            // 地址真的能取到数据（只读前 64 KB）
            val response = http.newCall(Request.Builder().url(stream.url).header("Range", "bytes=0-65535").build()).execute()
            response.use {
                println("取流：HTTP ${it.code} ${it.header("Content-Type")} ${it.header("Content-Range")}")
                assertTrue(it.code == 200 || it.code == 206)
                assertTrue(it.body.bytes().isNotEmpty())
            }
            val image = client.imageFor(movie, EmbyImageType.Primary, maxWidth = 300, withToken = true)
            assertNotNull(image)

            client.reportPlaybackStart(stream, 0)
            client.reportPlaybackProgress(stream, 30_000, isPaused = false)
            client.reportPlaybackStopped(stream, 30_000)
            println("进度上报：开始 / 进度 / 停止 均成功")
        } finally {
            client.logout()
            println("已退出登录")
        }
    }
}
