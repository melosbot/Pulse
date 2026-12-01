package io.github.melos.pulse

import io.github.melos.pulse.net.GotifyClient
import io.github.melos.pulse.net.GotifyError
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** REST 客户端与分页语义，使用 MockWebServer */
class GotifyClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client() = GotifyClient(server.url("/").toString().trimEnd('/'), "test-token")

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    @Test
    fun `请求带token与query`() = runBlocking {
        enqueue("""{"paging":{"size":0,"limit":100},"messages":[]}""")
        client().messages(limit = 100, since = 42)
        val request = server.takeRequest()
        assertEquals("test-token", request.getHeader("X-Gotify-Key"))
        assertTrue(request.path!!.contains("/message"))
        assertTrue(request.path!!.contains("limit=100"))
        assertTrue(request.path!!.contains("since=42"))
    }

    @Test
    fun `按应用分页读取消息走应用消息接口`() = runBlocking {
        enqueue(
            """{"paging":{"size":1,"limit":50,"since":41},"messages":[
                {"id":42,"appid":7,"message":"hello","date":"2026-08-08T10:00:42Z"}]}"""
        )

        val page = client().applicationMessages(appId = 7, limit = 50, since = 42)
        val request = server.takeRequest()

        assertEquals("GET", request.method)
        assertEquals("test-token", request.getHeader("X-Gotify-Key"))
        assertEquals("/application/7/message?limit=50&since=42", request.path)
        assertEquals(listOf(42L), page.messages.map { it.id })
        assertEquals(41L, page.paging.since)
    }

    @Test
    fun `状态401映射为unauthorized`() = runBlocking {
        enqueue("{}", 401)
        try {
            client().currentUser()
            fail("应抛出 Unauthorized")
        } catch (_: GotifyError.Unauthorized) {
        }
    }

    @Test
    fun `状态500映射为http错误`() = runBlocking {
        enqueue("{}", 500)
        try {
            client().currentUser()
            fail("应抛出 Http(500)")
        } catch (e: GotifyError.Http) {
            assertEquals(500, e.code)
        }
    }

    @Test
    fun `解码失败映射为invalidResponse`() = runBlocking {
        enqueue("not json", 200)
        try {
            client().currentUser()
            fail("应抛出 InvalidResponse")
        } catch (_: GotifyError.InvalidResponse) {
        }
    }

    /** 第一页已含 id<=afterID 的消息，说明覆盖完整，不应再请求第二页 */
    @Test
    fun `补拉在覆盖已知id后停止`() = runBlocking {
        enqueue(
            """{"paging":{"size":3,"limit":100,"since":4},"messages":[
                {"id":6,"appid":1,"message":"a","date":"2026-08-08T10:00:06Z"},
                {"id":5,"appid":1,"message":"b","date":"2026-08-08T10:00:05Z"},
                {"id":4,"appid":1,"message":"c","date":"2026-08-08T10:00:04Z"}]}"""
        )
        val newer = client().messagesNewer(afterID = 5)
        assertEquals(listOf(6L), newer.map { it.id })
        assertEquals(1, server.requestCount)
    }

    /** 第二页不满 limit 说明到底了；afterID=0 时全部返回 */
    @Test
    fun `补拉翻页直到页尽`() = runBlocking {
        enqueue(
            """{"paging":{"size":2,"limit":2,"since":8},"messages":[
                {"id":10,"appid":1,"message":"a","date":"2026-08-08T10:00:10Z"},
                {"id":9,"appid":1,"message":"b","date":"2026-08-08T10:00:09Z"}]}"""
        )
        enqueue(
            """{"paging":{"size":1,"limit":2,"since":null},"messages":[
                {"id":8,"appid":1,"message":"c","date":"2026-08-08T10:00:08Z"}]}"""
        )
        val newer = client().messagesNewer(afterID = 0)
        assertEquals(listOf(10L, 9L, 8L), newer.map { it.id })
        assertEquals(2, server.requestCount)
        server.takeRequest()
        assertTrue(server.takeRequest().path!!.contains("since=8"))
    }

    @Test
    fun `应用图标拼成绝对地址`() {
        val app = io.github.melos.pulse.model.GotifyApplication(id = 1, name = "x", image = "static/defaultapp.png")
        val url = client().imageUrl(app)
        assertTrue(url!!.endsWith("/static/defaultapp.png"))
    }

    /** 服务端自己算键时会解析最大 sortKey，遇到旧版写下的键直接 500，所以客户端显式给键 */
    @Test
    fun `新建应用带上显式 sortKey`() = runBlocking {
        enqueue("""{"id":1,"name":"x","token":"gtfya.abc","sortKey":"a5"}""")
        client().createApplication(name = "x", description = "", sortKey = "a5")
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertTrue(request.path!!.endsWith("/application"))
        assertTrue(request.body.readUtf8().contains("\"sortKey\":\"a5\""))
    }

    /** 500 只报 “HTTP 500” 没法排查，必须把服务端 errorDescription 带出来 */
    @Test
    fun `500 带出服务端错误原文`() = runBlocking {
        enqueue(
            """{"error":"Internal Server Error","errorCode":500,"errorDescription":"invalid order key head: 0"}""",
            code = 500
        )
        try {
            client().createApplication(name = "x", description = "")
            fail("应当抛出 GotifyError.Http")
        } catch (e: GotifyError.Http) {
            assertEquals(500, e.code)
            assertTrue(e.message!!.contains("invalid order key head: 0"))
        }
    }
}
