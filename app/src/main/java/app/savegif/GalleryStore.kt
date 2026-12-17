package app.savegif

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

object GalleryStore {
    fun save(context: Context, bytes: ByteArray, filename: String, mime: String) {
        write(context, filename, mime, video = false) { out -> out.write(bytes) }
    }

    fun saveVideo(context: Context, file: File, filename: String) {
        write(context, filename, "video/mp4", video = true) { out ->
            file.inputStream().use { it.copyTo(out) }
        }
    }

    private fun write(
        context: Context,
        filename: String,
        mime: String,
        video: Boolean,
        body: (java.io.OutputStream) -> Unit,
    ) {
        val folder = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (video) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/存GIF")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(collection, values)
                ?: throw UserMessage("系统没有允许保存到相册。")
            context.contentResolver.openOutputStream(uri)?.use(body)
                ?: throw UserMessage("系统没有允许保存到相册。")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            return
        }
        val dir = File(Environment.getExternalStoragePublicDirectory(folder), "存GIF")
        if (!dir.exists() && !dir.mkdirs()) {
            throw UserMessage("系统没有允许保存到相册。")
        }
        val dest = File(dir, filename)
        dest.outputStream().use(body)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
    }
}
