package app.savegif

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

object Net {
    private const val MAX_JSON = 1_000_000
    private const val MAX_MEDIA = 25 * 1024 * 1024

    fun getText(rawUrl: String, allowedHosts: Set<String>): String {
        val bytes = getBytes(
            rawUrl,
            allowedHosts,
            MAX_JSON,
            followRedirects = false,
            failure = "读不到这条帖子。请确认 VPN 已经代理「存 GIF」，再点一次。",
            timeout = "网络太慢，读帖子超时了。请确认 VPN 已经代理「存 GIF」，再点一次。",
        )
        return bytes.toString(Charsets.UTF_8)
    }

    fun download(rawUrl: String, allowedHosts: Set<String>, dest: File) {
        val bytes = getBytes(
            rawUrl,
            allowedHosts,
            MAX_MEDIA,
            followRedirects = true,
            failure = "视频下载失败。请确认 VPN 已经代理「存 GIF」，再点一次。",
            timeout = "网络太慢，视频没下完。请确认 VPN 已经代理「存 GIF」，再点一次。",
        )
        FileOutputStream(dest).use { it.write(bytes) }
    }

    private fun getBytes(
        rawUrl: String,
        allowedHosts: Set<String>,
        maxBytes: Int,
        followRedirects: Boolean,
        failure: String,
        timeout: String,
    ): ByteArray {
        var current = requireHost(rawUrl, allowedHosts)
        repeat(3) {
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("Accept", "*/*")
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
                )
            }
            try {
                val status = connection.responseCode
                if (status in 300..399) {
                    if (!followRedirects) {
                        throw UserMessage(failure)
                    }
                    val location = connection.getHeaderField("Location")
                        ?: throw UserMessage("视频地址跳转失败。")
                    current = requireHost(URL(URL(current), location).toString(), allowedHosts)
                    return@repeat
                }
                if (status == 404) {
                    throw UserMessage("这条帖子可能已被删除。")
                }
                if (status !in 200..299) {
                    throw UserMessage(failure)
                }
                val declared = connection.contentLengthLong
                if (declared > maxBytes) {
                    throw UserMessage("视频太大，没法转成 GIF。")
                }
                connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) {
                            throw UserMessage("视频太大，没法转成 GIF。")
                        }
                        output.write(buffer, 0, read)
                    }
                    return output.toByteArray()
                }
            } catch (error: UserMessage) {
                throw error
            } catch (_: SocketTimeoutException) {
                throw UserMessage(timeout)
            } catch (_: UnknownHostException) {
                throw UserMessage(failure)
            } catch (_: java.io.IOException) {
                throw UserMessage(failure)
            } finally {
                connection.disconnect()
            }
        }
        throw UserMessage("视频地址跳转失败。")
    }

    private fun requireHost(rawUrl: String, allowedHosts: Set<String>): String {
        val url = try {
            URL(rawUrl)
        } catch (_: Exception) {
            throw UserMessage("视频地址无效。")
        }
        val host = url.host?.lowercase().orEmpty()
        if (url.protocol != "https" || host !in allowedHosts || url.userInfo != null) {
            throw UserMessage("视频地址无效。")
        }
        if (url.port != -1 && url.port != 443) {
            throw UserMessage("视频地址无效。")
        }
        if (url.path.contains("..")) {
            throw UserMessage("视频地址无效。")
        }
        return url.toString()
    }
}
