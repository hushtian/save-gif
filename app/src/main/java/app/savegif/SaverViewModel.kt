package app.savegif

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Phase { Idle, Working, Ready, Error }

enum class MediaKind { Gif, Video, Photo }

data class ReadyFile(
    val bytes: ByteArray,
    val mime: String,
    val filename: String,
    val kind: MediaKind,
    val level: SizeLevel,
    val seconds: Int,
)

data class UiState(
    val url: String = "",
    val hint: String = "",
    val phase: Phase = Phase.Idle,
    val status: String = "",
    val error: String = "",
    val ready: ReadyFile? = null,
    val askSave: Boolean = false,
    val saved: Boolean = false,
    val cacheBytes: Long = 0,
    val screenName: String? = null,
)

class SaverViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var sourceId: String? = null
    private var sourceFile: File? = null
    private var sourceKind: MediaKind = MediaKind.Gif
    private var sourceSeconds: Int = 0
    private var photoBytes: ByteArray? = null
    private var photoMime: String? = null

    init {
        refreshCache()
    }

    fun setUrl(value: String) {
        _state.update { it.copy(url = value, saved = false) }
    }

    fun useSample() {
        _state.update {
            it.copy(
                url = SAMPLE,
                hint = "示例链接已填入，点保存为 GIF。",
                error = "",
                saved = false,
            )
        }
    }

    fun offerClipboard(text: String?, replace: Boolean) {
        val link = XLink.parse(text)
        if (link == null) {
            if (replace) {
                _state.update { it.copy(hint = "这段文字里没有 X 的帖子链接。") }
            }
            return
        }
        if (!replace && _state.value.url.isNotBlank()) return
        _state.update {
            it.copy(
                url = link.display,
                hint = if (replace) "已经把复制的链接填进输入框。" else "链接已经在输入框里，点下面的保存为 GIF 就行。",
                error = "",
                screenName = link.screenName,
            )
        }
    }

    fun consumeIntent(intent: Intent?) {
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        offerClipboard(text, replace = true)
    }

    fun dismissSave() {
        _state.update { it.copy(askSave = false) }
    }

    fun askSave() {
        if (_state.value.ready != null) _state.update { it.copy(askSave = true) }
    }

    fun convert(level: SizeLevel, ask: Boolean) {
        val link = XLink.parse(_state.value.url)
        if (link == null || _state.value.phase == Phase.Working) return
        _state.update {
            it.copy(
                phase = Phase.Working,
                error = "",
                saved = false,
                askSave = false,
                screenName = link.screenName,
                status = if (level == SizeLevel.Clear && it.ready == null) {
                    "正在下载视频并转成 GIF，一般几秒钟。"
                } else {
                    "正在按你选的大小重新做 GIF。"
                },
            )
        }
        viewModelScope.launch {
            try {
                val ready = withContext(Dispatchers.IO) { build(link, level) }
                _state.update {
                    it.copy(phase = Phase.Ready, status = "", ready = ready, askSave = ask, cacheBytes = cacheBytes())
                }
            } catch (error: UserMessage) {
                _state.update {
                    it.copy(
                        phase = Phase.Error,
                        status = "",
                        error = error.message ?: "转换失败了，过一会儿再试。",
                        cacheBytes = cacheBytes(),
                    )
                }
            } catch (_: Exception) {
                _state.update {
                    it.copy(
                        phase = Phase.Error,
                        status = "",
                        error = "网络中断了，再点一次保存为 GIF。",
                        cacheBytes = cacheBytes(),
                    )
                }
            }
        }
    }

    fun refreshCache() {
        _state.update { it.copy(cacheBytes = cacheBytes()) }
    }

    fun clearCache() {
        if (_state.value.phase == Phase.Working) return
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) {
                val files = cacheFiles()
                val total = files.sumOf { it.length() }
                files.forEach { it.delete() }
                sourceFile = null
                sourceId = null
                photoBytes = null
                photoMime = null
                total
            }
            _state.update {
                it.copy(
                    cacheBytes = 0,
                    hint = if (freed > 0) "已清除 ${formatBytes(freed)} 缓存。" else "没有需要清除的缓存。",
                )
            }
        }
    }

    fun save() {
        val ready = _state.value.ready ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    GalleryStore.save(getApplication(), ready.bytes, ready.filename, ready.mime)
                }
                _state.update { it.copy(saved = true, askSave = false) }
            } catch (error: UserMessage) {
                _state.update { it.copy(askSave = false, error = error.message ?: "系统没有允许保存到相册。") }
            } catch (_: Exception) {
                _state.update { it.copy(askSave = false, error = "系统没有允许保存到相册。") }
            }
        }
    }

    private fun build(link: XLink, level: SizeLevel): ReadyFile {
        ensureSource(link)
        val photo = photoBytes
        if (photo != null) {
            val mime = photoMime ?: "image/jpeg"
            val ext = if (mime == "image/png") "png" else "jpg"
            return ReadyFile(
                bytes = photo,
                mime = mime,
                filename = "x-${link.id}.$ext",
                kind = MediaKind.Photo,
                level = SizeLevel.Clear,
                seconds = 0,
            )
        }
        val file = sourceFile ?: throw UserMessage("视频下载失败。")
        if (sourceSeconds > 20) {
            throw UserMessage("这条超过 20 秒，转成 GIF 会太大。")
        }
        val clip = Frames.pixels(file, level, sourceSeconds * 1000L)
        val delay = (100 / level.fps).coerceAtLeast(2)
        val gif = GifEncoder.encode(clip.width, clip.height, clip.frames, delay, level.colors)
        if (gif.size < 100) throw UserMessage("视频转 GIF 失败了，换一条链接再试。")
        return ReadyFile(
            bytes = gif,
            mime = "image/gif",
            filename = "x-${link.id}${level.suffix}.gif",
            kind = sourceKind,
            level = level,
            seconds = sourceSeconds,
        )
    }

    private fun ensureSource(link: XLink) {
        if (sourceId == link.id && (sourceFile?.exists() == true || photoBytes != null)) return
        sourceId = null
        sourceFile = null
        photoBytes = null
        photoMime = null
        val media = TweetMedia.load(link)
        val app = getApplication<Application>()
        val dir = app.externalCacheDir ?: app.cacheDir
        val dest = File(dir, "source-${link.id}.mp4")
        Net.download(media.url, TweetMedia.MEDIA_HOSTS, dest)
        when {
            looksLikeMp4(dest) -> {
                val ms = Frames.durationMs(dest)
                sourceSeconds = ((ms + 999) / 1000).toInt()
                sourceKind = if (media.kind == "video") MediaKind.Video else MediaKind.Gif
                sourceFile = dest
                sourceId = link.id
            }
            looksLikePng(dest) || looksLikeJpeg(dest) -> {
                photoBytes = dest.readBytes()
                photoMime = if (looksLikePng(dest)) "image/png" else "image/jpeg"
                sourceKind = MediaKind.Photo
                sourceId = link.id
                dest.delete()
            }
            else -> {
                dest.delete()
                throw UserMessage("这条媒体的格式认不出来。")
            }
        }
    }

    private fun looksLikeMp4(file: File): Boolean {
        return readHead(file, 32).toString(Charsets.ISO_8859_1).contains("ftyp")
    }

    private fun looksLikeJpeg(file: File): Boolean {
        val head = readHead(file, 2)
        return head.size >= 2 && head[0] == 0xff.toByte() && head[1] == 0xd8.toByte()
    }

    private fun looksLikePng(file: File): Boolean {
        val head = readHead(file, 4)
        return head.size >= 4 && head[0] == 0x89.toByte() && head[1] == 0x50.toByte()
    }

    private fun readHead(file: File, count: Int): ByteArray {
        val buffer = ByteArray(count)
        val read = file.inputStream().use { it.read(buffer) }
        return if (read <= 0) ByteArray(0) else buffer.copyOf(read)
    }

    private fun cacheBytes(): Long = cacheFiles().sumOf { it.length() }

    private fun cacheFiles(): List<File> {
        val app = getApplication<Application>()
        return listOfNotNull(app.cacheDir, app.externalCacheDir).flatMap { dir ->
            dir.listFiles()?.filter { file ->
                file.isFile && file.name.startsWith("source-") && file.name.endsWith(".mp4")
            }.orEmpty()
        }
    }

    companion object {
        const val SAMPLE = "https://x.com/Jan21_27/status/2133054748484112821/photo/1"

        private fun formatBytes(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            if (bytes < 1024 * 1024) return "${bytes / 1024} KB"
            return "%.1f MB".format(bytes / (1024.0 * 1024.0))
        }
    }
}
