package app.savegif

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.File

enum class SizeLevel(val fps: Int, val maxWidth: Int, val colors: Int, val maxFrames: Int, val suffix: String) {
    Clear(8, 360, 128, 30, ""),
    Medium(8, 240, 64, 24, "-m"),
    Small(6, 160, 32, 18, "-s"),
}

object Frames {
    fun durationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            return retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            retriever.release()
        }
    }

    fun pixels(file: File, level: SizeLevel, durationMs: Long): ArgbClip {
        val count = ((durationMs * level.fps) / 1000L).toInt().coerceIn(1, level.maxFrames)
        val retriever = MediaMetadataRetriever()
        val bitmaps = ArrayList<Bitmap>(count)
        try {
            retriever.setDataSource(file.absolutePath)
            for (index in 0 until count) {
                val timeUs = if (durationMs <= 0L) 0L else index * durationMs * 1000L / count
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: continue
                bitmaps += frame
            }
        } finally {
            retriever.release()
        }
        if (bitmaps.isEmpty()) throw UserMessage("没有从视频里读出画面。")
        val first = scale(bitmaps[0], level.maxWidth)
        val width = first.width
        val height = first.height
        val frames = Array(bitmaps.size) { IntArray(width * height) }
        try {
            copyPixels(first, frames[0])
            for (i in 1 until bitmaps.size) {
                val scaled = scaleTo(bitmaps[i], width, height)
                try {
                    copyPixels(scaled, frames[i])
                } finally {
                    if (scaled !== bitmaps[i]) scaled.recycle()
                }
            }
        } finally {
            if (first !== bitmaps[0]) first.recycle()
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
        }
        return ArgbClip(width, height, frames)
    }

    private fun scale(bitmap: Bitmap, maxWidth: Int): Bitmap {
        if (bitmap.width <= maxWidth) return bitmap
        val height = (bitmap.height.toLong() * maxWidth / bitmap.width).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, maxWidth, height, true)
    }

    private fun scaleTo(bitmap: Bitmap, width: Int, height: Int): Bitmap {
        if (bitmap.width == width && bitmap.height == height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun copyPixels(bitmap: Bitmap, dest: IntArray) {
        bitmap.getPixels(dest, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }
}

data class ArgbClip(val width: Int, val height: Int, val frames: Array<IntArray>)
