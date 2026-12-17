package app.savegif

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

enum class SizeLevel(val fps: Int, val maxWidth: Int, val colors: Int, val maxFrames: Int, val suffix: String) {
    Clear(16, 360, 128, 90, ""),
    Medium(10, 240, 64, 40, "-m"),
    Small(8, 160, 32, 24, "-s"),
}

object Frames {
    fun durationMs(file: File): Long {
        normalize(file)
        return trackDurationMs(file)
    }

    fun pixels(file: File, level: SizeLevel, durationMs: Long): ArgbClip {
        normalize(file)
        val duration = trackDurationMs(file).takeIf { it > 0 } ?: durationMs
        try {
            val want = if (level == SizeLevel.Clear) level.maxFrames else frameCount(duration * 1000L, level)
            val clip = H264Frames.clip(file, want, level.maxWidth)
            if (clip != null && clip.frames.isNotEmpty()) {
                return ArgbClip(clip.width, clip.height, clip.frames, clip.delayCs)
            }
        } catch (_: Exception) {
        }
        val bitmaps = decode(file, level, duration).ifEmpty { retrieve(file, level, duration) }
        if (bitmaps.isEmpty()) {
            throw UserMessage("这台手机解不开视频里的画面，还没做成 GIF。")
        }
        return pack(bitmaps, level.maxWidth, delayCs(duration, bitmaps.size))
    }

    private fun normalize(file: File) {
        RandomAccessFile(file, "rw").use { raf ->
            val header = ByteArray(32)
            val read = raf.read(header)
            if (read < 12) return
            val slice = if (read == header.size) header else header.copyOf(read)
            if (!Mp4Compat.normalizeBrand(slice)) return
            raf.seek(0)
            raf.write(slice)
        }
    }

    private fun trackDurationMs(file: File): Long {
        val extractor = MediaExtractor()
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                open(extractor, pfd, file.length())
                var durationUs = 0L
                for (index in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(index)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationUs = format.getLong(MediaFormat.KEY_DURATION)
                        break
                    }
                }
                durationUs / 1000L
            }
        } catch (_: Exception) {
            0L
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun decode(file: File, level: SizeLevel, durationMs: Long): List<Bitmap> {
        for (software in listOf(false, true)) {
            val rendered = render(file, level, durationMs, software, ImageFormat.YUV_420_888)
            if (rendered.isNotEmpty()) return rendered
        }
        val buffered = pull(file, level, durationMs, software = true)
        if (buffered.isNotEmpty()) return buffered
        return emptyList()
    }

    private fun render(
        file: File,
        level: SizeLevel,
        durationMs: Long,
        software: Boolean,
        imageFormat: Int,
    ): List<Bitmap> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var reader: ImageReader? = null
        var started = false
        val kept = ArrayList<Bitmap>(level.maxFrames)
        var descriptor: ParcelFileDescriptor? = null
        try {
            descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            open(extractor, descriptor, file.length())
            val track = videoTrack(extractor) ?: return emptyList()
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return emptyList()
            if (!format.containsKey(MediaFormat.KEY_WIDTH) || !format.containsKey(MediaFormat.KEY_HEIGHT)) {
                return emptyList()
            }
            val width = format.getInteger(MediaFormat.KEY_WIDTH).coerceAtLeast(2)
            val height = format.getInteger(MediaFormat.KEY_HEIGHT).coerceAtLeast(2)
            val durationUs = trackDurationUs(format, durationMs)
            reader = ImageReader.newInstance(width, height, imageFormat, 3)
            decoder = if (software) softwareDecoder(mime) else MediaCodec.createDecoderByType(mime)
            if (decoder == null) return emptyList()
            decoder.configure(format, reader.surface, null, 0)
            decoder.start()
            started = true
            drainSurface(extractor, decoder, reader, kept, level, durationUs)
            return kept
        } catch (_: Exception) {
            kept.forEach { if (!it.isRecycled) it.recycle() }
            kept.clear()
            return emptyList()
        } finally {
            if (started) {
                try {
                    decoder?.stop()
                } catch (_: Exception) {
                }
            }
            try {
                decoder?.release()
            } catch (_: Exception) {
            }
            try {
                reader?.close()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
            try {
                descriptor?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun drainSurface(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        reader: ImageReader,
        kept: MutableList<Bitmap>,
        level: SizeLevel,
        durationUs: Long,
    ) {
        val want = frameCount(durationUs, level)
        val targets = LongArray(want) { index ->
            if (durationUs <= 0L) 0L else index * durationUs / want
        }
        var nextTarget = 0
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputFormat: MediaFormat? = null
        val deadline = SystemClock.elapsedRealtime() + 8_000L
        while (kept.size < want && SystemClock.elapsedRealtime() < deadline) {
            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val buffer = decoder.getInputBuffer(inIndex) ?: continue
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        val time = extractor.sampleTime.coerceAtLeast(0L)
                        decoder.queueInputBuffer(inIndex, 0, size, time, 0)
                        extractor.advance()
                    }
                }
            }
            when (val outIndex = decoder.dequeueOutputBuffer(info, 50_000)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> if (inputDone && kept.isNotEmpty()) return
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outputFormat = decoder.outputFormat
                else -> if (outIndex >= 0) {
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    val time = info.presentationTimeUs.coerceAtLeast(0L)
                    val take = !config && kept.size < want && shouldTake(durationUs, targets, nextTarget, time)
                    if (take) {
                        decoder.releaseOutputBuffer(outIndex, true)
                        val image = nextImage(reader)
                        if (image != null) {
                            try {
                                val full = cropToVisible(imageToBitmap(image), outputFormat ?: decoder.outputFormat)
                                val scaled = scale(full, level.maxWidth)
                                if (scaled !== full) full.recycle()
                                kept += scaled
                                if (durationUs > 0L) {
                                    while (nextTarget < targets.size && time + 1_000L >= targets[nextTarget]) {
                                        nextTarget++
                                    }
                                }
                            } finally {
                                image.close()
                            }
                        }
                    } else {
                        decoder.releaseOutputBuffer(outIndex, false)
                    }
                    if (eos || time > 20_000_000L) return
                }
            }
        }
    }

    private fun nextImage(reader: ImageReader): Image? {
        val deadline = SystemClock.elapsedRealtime() + 500L
        while (SystemClock.elapsedRealtime() < deadline) {
            val image = try {
                reader.acquireNextImage()
            } catch (_: Exception) {
                null
            }
            if (image != null) return image
            SystemClock.sleep(8)
        }
        return null
    }

    private fun shouldTake(durationUs: Long, targets: LongArray, nextTarget: Int, timeUs: Long): Boolean {
        if (durationUs <= 0L) return true
        return nextTarget < targets.size && timeUs + 1_000L >= targets[nextTarget]
    }

    private fun trackDurationUs(format: MediaFormat, durationMs: Long): Long {
        if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) > 0) {
            return format.getLong(MediaFormat.KEY_DURATION)
        }
        return if (durationMs > 0) durationMs * 1000L else 0L
    }

    private fun pull(file: File, level: SizeLevel, durationMs: Long, software: Boolean): List<Bitmap> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var started = false
        val kept = ArrayList<Bitmap>(level.maxFrames)
        var descriptor: ParcelFileDescriptor? = null
        try {
            descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            open(extractor, descriptor, file.length())
            val track = videoTrack(extractor) ?: return emptyList()
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return emptyList()
            val durationUs = trackDurationUs(format, durationMs)
            decoder = if (software) softwareDecoder(mime) else MediaCodec.createDecoderByType(mime)
            if (decoder == null) return emptyList()
            decoder.configure(format, null, null, 0)
            decoder.start()
            started = true
            drain(extractor, decoder, kept, level, durationUs)
            return kept
        } catch (_: Exception) {
            kept.forEach { if (!it.isRecycled) it.recycle() }
            kept.clear()
            return emptyList()
        } finally {
            if (started) {
                try {
                    decoder?.stop()
                } catch (_: Exception) {
                }
            }
            try {
                decoder?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
            try {
                descriptor?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun drain(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        kept: MutableList<Bitmap>,
        level: SizeLevel,
        durationUs: Long,
    ) {
        val want = frameCount(durationUs, level)
        val targets = LongArray(want) { index ->
            if (durationUs <= 0L) 0L else index * durationUs / want
        }
        var nextTarget = 0
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        val deadline = SystemClock.elapsedRealtime() + 8_000L
        while (kept.size < want && SystemClock.elapsedRealtime() < deadline) {
            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val buffer = decoder.getInputBuffer(inIndex) ?: continue
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        val time = extractor.sampleTime.coerceAtLeast(0L)
                        decoder.queueInputBuffer(inIndex, 0, size, time, 0)
                        extractor.advance()
                    }
                }
            }
            when (val outIndex = decoder.dequeueOutputBuffer(info, 50_000)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> if (inputDone && kept.isNotEmpty()) return
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                else -> if (outIndex >= 0) {
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val time = info.presentationTimeUs.coerceAtLeast(0L)
                    val take = info.size > 0 && kept.size < want && shouldTake(durationUs, targets, nextTarget, time)
                    if (take) {
                        val full = frameFromBuffer(decoder, outIndex, info)
                        if (full != null) {
                            val scaled = scale(full, level.maxWidth)
                            if (scaled !== full) full.recycle()
                            kept += scaled
                            if (durationUs > 0L) {
                                while (nextTarget < targets.size && time + 1_000L >= targets[nextTarget]) {
                                    nextTarget++
                                }
                            }
                        }
                    }
                    decoder.releaseOutputBuffer(outIndex, false)
                    if (eos || time > 20_000_000L) return
                }
            }
        }
    }

    private fun frameCount(durationUs: Long, level: SizeLevel): Int {
        if (durationUs <= 0L) return level.maxFrames
        return ((durationUs / 1000L) * level.fps / 1000L).toInt().coerceIn(1, level.maxFrames)
    }

    private fun frameFromBuffer(decoder: MediaCodec, index: Int, info: MediaCodec.BufferInfo): Bitmap? {
        val image = try {
            decoder.getOutputImage(index)
        } catch (_: Exception) {
            null
        }
        if (image != null) {
            try {
                return imageToBitmap(image)
            } catch (_: Exception) {
                return null
            } finally {
                image.close()
            }
        }
        return bitmapFromRaw(decoder, index, info)
    }

    private fun imageToBitmap(image: Image): Bitmap {
        if (image.format == ImageFormat.YUV_420_888 && image.planes.size >= 3) {
            return yuvToBitmap(image)
        }
        return packedToBitmap(image)
    }

    private fun packedToBitmap(image: Image): Bitmap {
        val crop = image.cropRect
        val width = crop.width().coerceAtLeast(1)
        val height = crop.height().coerceAtLeast(1)
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixels = IntArray(width * height)
        val pixelStride = plane.pixelStride.coerceAtLeast(4)
        for (row in 0 until height) {
            for (col in 0 until width) {
                val index = buffer.position() + (crop.top + row) * plane.rowStride + (crop.left + col) * pixelStride
                if (index + 3 >= buffer.limit()) continue
                val r = buffer.get(index).toInt() and 0xff
                val g = buffer.get(index + 1).toInt() and 0xff
                val b = buffer.get(index + 2).toInt() and 0xff
                val a = buffer.get(index + 3).toInt() and 0xff
                pixels[row * width + col] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun bitmapFromRaw(decoder: MediaCodec, index: Int, info: MediaCodec.BufferInfo): Bitmap? {
        val format = try {
            decoder.outputFormat
        } catch (_: Exception) {
            return null
        }
        val buffer = decoder.getOutputBuffer(index)?.duplicate() ?: return null
        val end = (info.offset + info.size).coerceAtMost(buffer.capacity())
        if (info.offset < 0 || info.size <= 0 || info.offset >= end) return null
        buffer.position(info.offset)
        buffer.limit(end)
        if (!format.containsKey(MediaFormat.KEY_COLOR_FORMAT)) return null
        val color = format.getInteger(MediaFormat.KEY_COLOR_FORMAT)
        val width = visibleSize(format, MediaFormat.KEY_WIDTH, "crop-left", "crop-right")
        val height = visibleSize(format, MediaFormat.KEY_HEIGHT, "crop-top", "crop-bottom")
        if (width <= 0 || height <= 0) return null
        val stride = format.integer(MediaFormat.KEY_STRIDE, width).coerceAtLeast(width)
        val slice = format.integer(MediaFormat.KEY_SLICE_HEIGHT, height).coerceAtLeast(height)
        val bytes = ByteArray(buffer.remaining())
        buffer.duplicate().get(bytes)
        return when (color) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar ->
                planarToBitmap(bytes, width, height, stride, slice)
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar,
            0x7F000001,
            -> semiPlanarToBitmap(bytes, width, height, stride, slice)
            else -> null
        }
    }

    private fun visibleSize(format: MediaFormat, sizeKey: String, lowKey: String, highKey: String): Int {
        if (format.containsKey(lowKey) && format.containsKey(highKey)) {
            return (format.getInteger(highKey) - format.getInteger(lowKey) + 1).coerceAtLeast(1)
        }
        return if (format.containsKey(sizeKey)) format.getInteger(sizeKey) else 0
    }

    private fun MediaFormat.integer(key: String, fallback: Int): Int {
        if (!containsKey(key)) return fallback
        val value = getInteger(key)
        return if (value > 0) value else fallback
    }

    private fun planarToBitmap(bytes: ByteArray, width: Int, height: Int, stride: Int, slice: Int): Bitmap {
        val pixels = IntArray(width * height)
        val uBase = stride * slice
        val vBase = uBase + (stride / 2) * (slice / 2)
        var offset = 0
        for (row in 0 until height) {
            for (col in 0 until width) {
                val y = sample(bytes, row * stride + col)
                val u = sample(bytes, uBase + (row / 2) * (stride / 2) + col / 2)
                val v = sample(bytes, vBase + (row / 2) * (stride / 2) + col / 2)
                pixels[offset++] = yuvToRgb(y, u, v)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun semiPlanarToBitmap(bytes: ByteArray, width: Int, height: Int, stride: Int, slice: Int): Bitmap {
        val pixels = IntArray(width * height)
        val uvBase = stride * slice
        var offset = 0
        for (row in 0 until height) {
            for (col in 0 until width) {
                val y = sample(bytes, row * stride + col)
                val uv = uvBase + (row / 2) * stride + (col and 1.inv())
                val u = sample(bytes, uv)
                val v = sample(bytes, uv + 1)
                pixels[offset++] = yuvToRgb(y, u, v)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun sample(bytes: ByteArray, index: Int): Int {
        if (index < 0 || index >= bytes.size) return 128
        return bytes[index].toInt() and 0xff
    }

    private fun cropToVisible(bitmap: Bitmap, format: MediaFormat): Bitmap {
        if (!format.containsKey("crop-left") || !format.containsKey("crop-top") ||
            !format.containsKey("crop-right") || !format.containsKey("crop-bottom")
        ) {
            return bitmap
        }
        val left = format.getInteger("crop-left")
        val top = format.getInteger("crop-top")
        val width = format.getInteger("crop-right") - left + 1
        val height = format.getInteger("crop-bottom") - top + 1
        if (width <= 0 || height <= 0 || left < 0 || top < 0) return bitmap
        if (left + width > bitmap.width || top + height > bitmap.height) return bitmap
        if (left == 0 && top == 0 && width == bitmap.width && height == bitmap.height) return bitmap
        val cropped = Bitmap.createBitmap(bitmap, left, top, width, height)
        if (cropped !== bitmap) bitmap.recycle()
        return cropped
    }

    private fun yuvToBitmap(image: Image): Bitmap {
        val crop = image.cropRect
        val width = crop.width().coerceAtLeast(1)
        val height = crop.height().coerceAtLeast(1)
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val pixels = IntArray(width * height)
        var offset = 0
        for (row in 0 until height) {
            val yRow = crop.top + row
            val uvRow = yRow / 2
            for (col in 0 until width) {
                val x = crop.left + col
                val y = byteAt(yPlane.buffer, yRow * yPlane.rowStride + x)
                val u = byteAt(uPlane.buffer, uvRow * uPlane.rowStride + (x / 2) * uPlane.pixelStride)
                val v = byteAt(vPlane.buffer, uvRow * vPlane.rowStride + (x / 2) * vPlane.pixelStride)
                pixels[offset++] = yuvToRgb(y, u, v)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun byteAt(buffer: ByteBuffer, index: Int): Int {
        val actual = buffer.position() + index
        if (actual < 0 || actual >= buffer.limit()) return 128
        return buffer.get(actual).toInt() and 0xff
    }

    private fun yuvToRgb(y: Int, u: Int, v: Int): Int {
        val c = y - 16
        val d = u - 128
        val e = v - 128
        val r = (298 * c + 409 * e + 128) shr 8
        val g = (298 * c - 100 * d - 208 * e + 128) shr 8
        val b = (298 * c + 516 * d + 128) shr 8
        return (0xff shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }

    private fun retrieve(file: File, level: SizeLevel, durationMs: Long): List<Bitmap> {
        val count = frameCount(durationMs * 1000L, level)
        val retriever = MediaMetadataRetriever()
        val bitmaps = ArrayList<Bitmap>(count)
        var descriptor: ParcelFileDescriptor? = null
        try {
            descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                retriever.setDataSource(file.absolutePath)
            } catch (_: Exception) {
                retriever.setDataSource(descriptor.fileDescriptor, 0, file.length())
            }
            for (index in 0 until count) {
                val frame = frameAt(retriever, index, count, durationMs) ?: continue
                val software = softwareCopy(frame)
                val scaled = scale(software, level.maxWidth)
                if (scaled !== software) software.recycle()
                bitmaps += scaled
            }
        } catch (_: Exception) {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            bitmaps.clear()
        } finally {
            retriever.release()
            try {
                descriptor?.close()
            } catch (_: Exception) {
            }
        }
        return bitmaps
    }

    private fun frameAt(retriever: MediaMetadataRetriever, index: Int, count: Int, durationMs: Long): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            val total = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                ?.toIntOrNull() ?: 0
            if (total > 0) {
                val frameIndex = (index.toLong() * total / count).toInt().coerceIn(0, total - 1)
                retriever.getFrameAtIndex(frameIndex)?.let { return it }
            }
        }
        val timeUs = if (durationMs <= 0L) 0L else index * durationMs * 1000L / count
        return retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }

    private fun softwareCopy(bitmap: Bitmap): Bitmap {
        if (bitmap.config != Bitmap.Config.HARDWARE) return bitmap
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return bitmap
        bitmap.recycle()
        return copy
    }

    private fun delayCs(durationMs: Long, frames: Int): Int {
        if (durationMs <= 0L || frames <= 0) return 6
        return (durationMs.toDouble() / frames / 10.0).toInt().coerceIn(2, 50)
    }

    private fun pack(bitmaps: List<Bitmap>, maxWidth: Int, delayCs: Int): ArgbClip {
        val first = scale(bitmaps[0], maxWidth)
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
        return ArgbClip(width, height, frames, delayCs)
    }

    private fun open(extractor: MediaExtractor, descriptor: ParcelFileDescriptor, length: Long) {
        try {
            extractor.setDataSource(descriptor.fileDescriptor, 0, length)
        } catch (_: Exception) {
            extractor.setDataSource(descriptor.fileDescriptor)
        }
    }

    private fun videoTrack(extractor: MediaExtractor): Int? {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) return index
        }
        return null
    }

    private fun softwareDecoder(mime: String): MediaCodec? {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (info.isEncoder) continue
            if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue
            val name = info.name.lowercase()
            if (!name.startsWith("omx.google.") && !name.startsWith("c2.android.")) continue
            return MediaCodec.createByCodecName(info.name)
        }
        return null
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

data class ArgbClip(val width: Int, val height: Int, val frames: Array<IntArray>, val delayCs: Int)
