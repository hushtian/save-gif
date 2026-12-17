package app.savegif

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest

private val Paper = Color(0xFFE7E4DE)
private val Ink = Color(0xFF1C1917)
private val Muted = Color(0xFF57534E)
private val Blue = Color(0xFF1D4ED8)

@Composable
fun SaverScreen(model: SaverViewModel) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val link = XLink.parse(state.url)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                model.offerClipboard(clipboardText(context), replace = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.save()
    }
    val videoPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.saveVideo()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Paper)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            OutlinedButton(
                onClick = { model.offerClipboard(clipboardText(context), replace = true) },
                shape = RoundedCornerShape(24.dp),
            ) {
                Mark()
                Text(if (link != null) "  已填入链接" else "  打开链接")
            }
        }
        if (state.hint.isNotBlank()) {
            Text(
                state.hint,
                color = Muted,
                fontSize = 12.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color.White)
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mark(large = true)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("存 GIF", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Text("X 上的 GIF，存成真正的 GIF", color = Muted, fontSize = 13.sp)
                }
            }
            Text(
                "复制 X 上的 GIF 链接。那种链接下载下来是视频，这里会转成 GIF。太大可以再压缩，确认后保存到相册。",
                color = Color(0xFF44403C),
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 16.dp),
            )
            OutlinedTextField(
                value = state.url,
                onValueChange = model::setUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                label = { Text("GIF 链接") },
                placeholder = { Text("粘贴 x.com 的帖子链接") },
                singleLine = true,
                enabled = state.phase != Phase.Working,
            )
            if (state.url.isNotBlank() && link == null) {
                Text("这还不是 X 的帖子链接。", color = Color(0xFFB45309), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
            if (link?.screenName != null) {
                Text("识别到 @${link.screenName} 的帖子", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
            Button(
                onClick = { model.convert(SizeLevel.Clear, ask = true) },
                enabled = link != null && state.phase != Phase.Working,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .height(48.dp),
            ) {
                if (state.phase == Phase.Working) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                    Text("  请稍等")
                } else {
                    Text("保存为 GIF")
                }
            }
            if (state.status.isNotBlank()) {
                Text(state.status, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
            if (state.error.isNotBlank()) {
                Text(state.error, color = Color(0xFFB91C1C), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
            if (state.videoSaved) {
                Text(
                    "原视频已保存。打开相册，切到「视频」，文件夹是「存GIF」。",
                    color = Color(0xFF166534),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
            } else if (state.videoReady && state.phase != Phase.Working) {
                OutlinedButton(
                    onClick = model::askSaveVideo,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) { Text("把原视频存到相册") }
            }
            val ready = state.ready
            if (ready != null) {
                GifPreview(ready.bytes)
                Text(caption(ready), color = Color(0xFF44403C), fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                if (ready.kind != MediaKind.Photo) {
                    Text("大小", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(SizeLevel.Clear to "清晰", SizeLevel.Medium to "压缩", SizeLevel.Small to "更小").forEach { (level, label) ->
                            val selected = ready.level == level
                            if (selected) {
                                Button(
                                    onClick = {},
                                    modifier = Modifier.weight(1f),
                                    enabled = state.phase != Phase.Working,
                                ) { Text(label) }
                            } else {
                                OutlinedButton(
                                    onClick = { model.convert(level, ask = false) },
                                    modifier = Modifier.weight(1f),
                                    enabled = state.phase != Phase.Working,
                                ) { Text(label) }
                            }
                        }
                    }
                    Text(
                        "文件太大就点「压缩」或「更小」，预览会换成更小的 GIF。",
                        color = Muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (state.saved) {
                    Text("已保存到相册的「存GIF」文件夹。", color = Color(0xFF166534), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                } else {
                    OutlinedButton(
                        onClick = { model.askSave() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    ) { Text(if (ready.kind == MediaKind.Photo) "保存图片到手机" else "保存到手机") }
                }
            } else if (state.phase != Phase.Working) {
                TextButton(onClick = model::useSample, modifier = Modifier.padding(top = 8.dp)) {
                    Text("填入示例链接")
                }
            }
            Text(
                "1. 在 X 或微信里复制 GIF 帖子链接。\n2. 回到这里，点最上方的「打开链接」。\n3. 点「保存为 GIF」。太大就点「压缩」或「更小」，再保存到相册。",
                color = Muted,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
        Text(
            "手机系统顶部那条「打开网址」是系统弹的。打开本应用后，点最上方的「打开链接」，刚复制的 X 链接会填进输入框。从微信分享文字到「存 GIF」也可以。",
            color = Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
        )
    }

    val ready = state.ready
    if (state.askSave && ready != null) {
        AlertDialog(
            onDismissRequest = model::dismissSave,
            title = { Text(if (ready.kind == MediaKind.Photo) "保存图片到手机？" else "保存 GIF 到手机？") },
            text = {
                Text(
                    if (ready.kind == MediaKind.Photo) {
                        "大约 ${formatSize(ready.bytes.size)}。确认后会放进相册的「存GIF」文件夹。"
                    } else {
                        "${levelName(ready.level)}这一档大约 ${formatSize(ready.bytes.size)}。确认后会放进相册的「存GIF」文件夹。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (needsStoragePermission(context)) {
                        permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        model.save()
                    }
                }) { Text("保存到手机") }
            },
            dismissButton = {
                TextButton(onClick = model::dismissSave) { Text("先不保存") }
            },
        )
    }
    if (state.askSaveVideo) {
        AlertDialog(
            onDismissRequest = model::dismissSave,
            title = { Text("把原视频存到相册？") },
            text = { Text("这份还没转成 GIF。确认后会出现在相册的视频里，文件夹是「存GIF」，文件是 mp4。") },
            confirmButton = {
                TextButton(onClick = {
                    if (needsStoragePermission(context)) {
                        videoPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        model.saveVideo()
                    }
                }) { Text("保存到手机") }
            },
            dismissButton = {
                TextButton(onClick = model::dismissSave) { Text("先不保存") }
            },
        )
    }
}

@Composable
private fun Mark(large: Boolean = false) {
    val size = if (large) 48.dp else 28.dp
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(if (large) 16.dp else 8.dp))
            .background(Blue),
        contentAlignment = Alignment.Center,
    ) {
        Text("G", color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (large) 20.sp else 14.sp)
    }
}

@Composable
private fun GifPreview(bytes: ByteArray) {
    val context = LocalContext.current
    val loader = remember(context) {
        ImageLoader.Builder(context).components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory())
            add(GifDecoder.Factory())
        }.build()
    }
    AsyncImage(
        model = ImageRequest.Builder(context).data(bytes).build(),
        imageLoader = loader,
        contentDescription = "转好的 GIF 预览",
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .height(240.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFF5F5F4)),
    )
}

private fun clipboardText(context: Context): String? {
    val manager = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = manager.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}

private fun needsStoragePermission(context: Context): Boolean {
    return Build.VERSION.SDK_INT <= 28 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
}

private fun caption(ready: ReadyFile): String {
    val kind = when (ready.kind) {
        MediaKind.Photo -> "这是一张静图，不是 GIF。可以原图保存到相册。"
        MediaKind.Video -> "这是一段视频，已经转成 GIF。"
        MediaKind.Gif -> "这条 GIF 在 X 上下载下来是视频，已经转成真正的 GIF。"
    }
    val seconds = if (ready.seconds > 0) "大约 ${ready.seconds} 秒。" else ""
    return kind + seconds + "这一档是${levelName(ready.level)}，文件 ${formatSize(ready.bytes.size)}。"
}

private fun levelName(level: SizeLevel) = when (level) {
    SizeLevel.Clear -> "清晰"
    SizeLevel.Medium -> "压缩"
    SizeLevel.Small -> "更小"
}

private fun formatSize(bytes: Int): String {
    if (bytes <= 0) return "大小未知"
    if (bytes < 1024 * 1024) return "${(bytes / 1024).coerceAtLeast(1)} KB"
    return "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
