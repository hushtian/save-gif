package app.savegif

import org.json.JSONObject

data class RemoteMedia(val kind: String, val url: String)

object TweetMedia {
    private val API_HOSTS = setOf(
        "cdn.syndication.twimg.com",
        "api.fxtwitter.com",
        "api.vxtwitter.com",
    )
    val MEDIA_HOSTS = setOf("video.twimg.com", "pbs.twimg.com")

    fun load(link: XLink): RemoteMedia {
        val urls = ArrayList<String>(3)
        urls += Syndication.url(link.id)
        if (link.screenName != null) {
            urls += "https://api.fxtwitter.com/${link.screenName}/status/${link.id}"
            urls += "https://api.vxtwitter.com/${link.screenName}/status/${link.id}"
        } else {
            urls += "https://api.fxtwitter.com/status/${link.id}"
            urls += "https://api.vxtwitter.com/Twitter/status/${link.id}"
        }
        var last = UserMessage("读不到这条帖子。请确认 VPN 已经代理「存 GIF」，再点一次。")
        for (url in urls) {
            try {
                val json = JSONObject(Net.getText(url, API_HOSTS))
                val picked = pick(extractAny(json), link.index)
                if (picked != null) return picked
                last = UserMessage("这条帖子里没有 GIF、视频或图片。")
            } catch (error: UserMessage) {
                last = error
            } catch (_: Exception) {
                last = UserMessage("读不到这条帖子。请确认 VPN 已经代理「存 GIF」，再点一次。")
            }
        }
        throw last
    }

    private fun extractAny(json: JSONObject): List<RemoteMedia> {
        val fromApi = extract(json)
        if (fromApi.isNotEmpty()) return fromApi
        return fromSyndication(json)
    }

    private fun fromSyndication(json: JSONObject): List<RemoteMedia> {
        val array = json.optJSONArray("mediaDetails") ?: return emptyList()
        val items = ArrayList<RemoteMedia>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val kind = kindOf(item.optString("type")) ?: continue
            val url = mediaUrl(item) ?: continue
            items += RemoteMedia(kind, url)
        }
        return items
    }

    private fun mediaUrl(item: JSONObject): String? {
        val variants = item.optJSONObject("video_info")?.optJSONArray("variants")
        if (variants != null) {
            var best: String? = null
            var bitrate = -1
            for (i in 0 until variants.length()) {
                val variant = variants.optJSONObject(i) ?: continue
                val url = variant.optString("url")
                if (!url.startsWith("https://video.twimg.com/") && !url.startsWith("https://pbs.twimg.com/")) continue
                val rate = variant.optInt("bitrate", 0)
                if (best == null || rate >= bitrate) {
                    best = url
                    bitrate = rate
                }
            }
            if (best != null) return best
        }
        val photo = item.optString("media_url_https")
        if (photo.startsWith("https://pbs.twimg.com/")) return photo
        return null
    }

    private fun extract(json: JSONObject): List<RemoteMedia> {
        val tweet = json.optJSONObject("tweet") ?: json
        val media = tweet.optJSONObject("media")
        val array = media?.optJSONArray("all") ?: tweet.optJSONArray("media_extended") ?: return emptyList()
        val items = ArrayList<RemoteMedia>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val kind = kindOf(item.optString("type")) ?: continue
            val url = item.optString("url")
            if (url.isBlank()) continue
            items += RemoteMedia(kind, url)
        }
        return items
    }

    private fun kindOf(type: String): String? = when (type.lowercase()) {
        "gif", "animated_gif" -> "gif"
        "video" -> "video"
        "photo", "image" -> "photo"
        else -> null
    }

    private fun pick(items: List<RemoteMedia>, index: Int?): RemoteMedia? {
        if (items.isEmpty()) return null
        if (index != null && index in 1..items.size) return items[index - 1]
        return items.firstOrNull { it.kind == "gif" }
            ?: items.firstOrNull { it.kind == "video" }
            ?: items.first()
    }
}
