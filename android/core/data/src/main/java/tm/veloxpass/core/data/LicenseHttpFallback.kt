package tm.veloxpass.core.data

import java.net.HttpURLConnection
import java.net.URL

internal object LicenseHttpFallback {
    fun postJson(urlStr: String, bodyJson: String, timeoutMs: Int = 9_000): String {
        val url = URL(urlStr)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "VeloxPass-Android/1.0")
        }
        return try {
            conn.outputStream.use { os ->
                os.write(bodyJson.toByteArray(Charsets.UTF_8))
                os.flush()
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (status !in 200..299) {
                error("Gate HTTP $status: ${text.take(180)}")
            }
            text
        } finally {
            conn.disconnect()
        }
    }
}
