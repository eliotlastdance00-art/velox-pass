package tm.veloxpass.core.data

import uniffi.velox_app_ffi.FfiException
import uniffi.velox_app_ffi.FfiHttpHeader
import uniffi.velox_app_ffi.FfiNativeHttpRequest
import uniffi.velox_app_ffi.FfiNativeHttpResponse
import uniffi.velox_app_ffi.FfiNativeHttpTransport
import java.io.IOException
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.URL

internal object AndroidNativeHttpBridge : FfiNativeHttpTransport {

    private val cookieManager = CookieManager(null, CookiePolicy.ACCEPT_ALL)

    override fun execute(request: FfiNativeHttpRequest): FfiNativeHttpResponse {
        val timeoutMs = request.timeoutMs.toInt().coerceIn(5_000, 30_000)
        val url = URL(request.url)
        val conn = openConnection(url, request.method, timeoutMs, request.headers)
        return try {
            writeRequestBody(conn, request.method, request.body)
            val status = conn.responseCode
            runCatching { cookieManager.put(url.toURI(), conn.headerFields) }
            val respHeaders = extractResponseHeaders(conn)
            val respBytes = readResponseBytes(conn, status)
            FfiNativeHttpResponse(
                status = status.toUShort(),
                headers = respHeaders,
                body = respBytes,
            )
        } catch (err: IOException) {
            throw FfiException.Protocol(err.message ?: err.javaClass.simpleName)
        } catch (err: SecurityException) {
            throw FfiException.Protocol(err.message ?: err.javaClass.simpleName)
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(
        url: URL,
        method: String,
        timeoutMs: Int,
        headers: List<FfiHttpHeader>,
    ): HttpURLConnection {
        return (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method.uppercase()
            connectTimeout = minOf(timeoutMs, 12_000)
            readTimeout = timeoutMs
            instanceFollowRedirects = false
            useCaches = false
            var hasCookieHeader = false
            for (h in headers) {
                if (h.name.equals("Cookie", ignoreCase = true)) {
                    hasCookieHeader = true
                }
                setRequestProperty(h.name, h.value)
            }
            if (!hasCookieHeader) {
                val cookies = runCatching {
                    cookieManager.get(url.toURI(), emptyMap())["Cookie"]
                }.getOrNull().orEmpty().filter { it.isNotBlank() }
                if (cookies.isNotEmpty()) {
                    setRequestProperty("Cookie", cookies.joinToString("; "))
                }
            }
        }
    }

    private fun writeRequestBody(
        conn: HttpURLConnection,
        method: String,
        body: ByteArray?,
    ) {
        val upper = method.uppercase()
        if (upper != "POST" && upper != "PUT" && upper != "PATCH") return
        conn.doOutput = true
        if (body == null || body.isEmpty()) {
            conn.setFixedLengthStreamingMode(0)
            return
        }
        conn.setFixedLengthStreamingMode(body.size)
        conn.outputStream.use { os ->
            os.write(body)
            os.flush()
        }
    }

    private fun extractResponseHeaders(conn: HttpURLConnection): List<FfiHttpHeader> {
        val out = ArrayList<FfiHttpHeader>(8)
        for ((key, values) in conn.headerFields) {
            val name = key?.takeIf { it.isNotBlank() } ?: continue
            for (value in values) {
                if (value != null) {
                    out += FfiHttpHeader(name = name, value = value)
                }
            }
        }
        return out
    }

    private fun readResponseBytes(conn: HttpURLConnection, status: Int): ByteArray {
        val stream = if (status in 200..299) {
            conn.inputStream
        } else {
            conn.errorStream ?: conn.inputStream
        } ?: return ByteArray(0)
        return stream.use { it.readBytes() }
    }
}
