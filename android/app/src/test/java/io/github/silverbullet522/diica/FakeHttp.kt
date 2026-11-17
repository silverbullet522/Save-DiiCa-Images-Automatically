package io.github.silverbullet522.diica

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer

/** A canned HTTP reply. failOnce makes the first read of the body fail mid-stream. */
data class Reply(
    val body: ByteArray,
    val mime: String = "image/jpeg",
    val code: Int = 200,
    val failOnce: Boolean = false,
)

/** An in-process HTTP layer: every request is recorded and answered by route. */
class FakeHttp(var route: (Request) -> Reply) {
    val requests = mutableListOf<Request>()
    val bodies = mutableListOf<String>()

    val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val request = chain.request()
        synchronized(this) {
            requests += request
            bodies += request.body?.let { body -> Buffer().also { body.writeTo(it) }.readUtf8() } ?: ""
        }
        val reply = route(request)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(reply.code)
            .message(if (reply.code == 200) "OK" else "Error")
            .header("Content-Type", reply.mime)
            .header("Content-Length", reply.body.size.toString())
            .body(if (reply.failOnce) failingBody(reply) else reply.body.toResponseBody(reply.mime.toMediaType()))
            .build()
    }).build()

    fun urls(): List<String> = synchronized(this) { requests.map { it.url.toString() } }

    private fun failingBody(reply: Reply): ResponseBody = object : ResponseBody() {
        override fun contentType() = reply.mime.toMediaType()
        override fun contentLength() = reply.body.size.toLong()
        override fun source(): BufferedSource = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long = throw IOException("connection interrupted")
            override fun timeout() = Timeout.NONE
            override fun close() {}
        }.buffer()
    }
}

fun json(text: String) = Reply(text.toByteArray(), "application/json")
