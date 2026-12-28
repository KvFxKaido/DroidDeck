package com.droiddeck.launcher.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import java.io.File
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class WatchFrame(val file: File, val aspect: Float)

/** Pictures taken from the videos themselves, kept in the cache. */
internal object WatchFrames {
    private const val TAG = "WatchFrames"
    private const val WIDTH = 1920
    private const val HEIGHT = 1080
    private const val KEEP = 40
    private val EARLIER_MS = longArrayOf(0L, 1_500L, 3_500L, 6_000L)
    private val one = Mutex()

    /** The picture at [atMs]. Without it, one from the opening minutes, which gives nothing away. */
    suspend fun of(context: Context, video: File, atMs: Long?): WatchFrame? = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "watch-frames")
        val key = "${video.path}|${video.length()}|${atMs?.div(1_000) ?: "start"}"
        val kept = File(folder, "${java.util.UUID.nameUUIDFromBytes(key.toByteArray())}.jpg")
        one.withLock {
            if (!kept.isFile) runCatching { take(video, atMs)?.let { store(it, kept) } }.onFailure { Log.w(TAG, "no picture of ${video.name}", it) }
        }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(kept.path, size)
        if (size.outWidth > 0 && size.outHeight > 0) WatchFrame(kept, size.outWidth.toFloat() / size.outHeight) else null
    }

    private fun take(video: File, atMs: Long?): Bitmap? {
        val source = MediaMetadataRetriever()
        try {
            source.setDataSource(video.path)
            val length = source.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val at = atMs ?: minOf(90_000L, length / 10)
            var best: Bitmap? = null
            var bestScore = -1f
            for (earlier in EARLIER_MS) {
                val frame = frame(source, (at - earlier).coerceAtLeast(0L)) ?: continue
                val score = detail(frame)
                if (score > bestScore) {
                    best = frame
                    bestScore = score
                }
                if (score >= ENOUGH_DETAIL) break
            }
            return best
        } finally {
            source.release()
        }
    }

    private fun frame(source: MediaMetadataRetriever, ms: Long): Bitmap? = if (Build.VERSION.SDK_INT >= 27) {
        source.getScaledFrameAtTime(ms * 1_000, MediaMetadataRetriever.OPTION_CLOSEST, WIDTH, HEIGHT)
    } else {
        source.getFrameAtTime(ms * 1_000, MediaMetadataRetriever.OPTION_CLOSEST)
    }

    private fun detail(frame: Bitmap): Float {
        val small = Bitmap.createScaledBitmap(frame, 48, 27, true)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        return detail(pixels)
    }

    internal const val ENOUGH_DETAIL = 24f

    /** How far the brightness of [pixels] spreads: near 0 for a fade to black or a plain card. */
    internal fun detail(pixels: IntArray): Float {
        val light = pixels.map { 0.299f * (it shr 16 and 0xFF) + 0.587f * (it shr 8 and 0xFF) + 0.114f * (it and 0xFF) }
        val mean = light.average().toFloat()
        return sqrt(light.fold(0f) { sum, value -> sum + (value - mean) * (value - mean) } / light.size.coerceAtLeast(1))
    }

    private fun store(frame: Bitmap, to: File) {
        to.parentFile?.mkdirs()
        val part = File(to.path + ".part")
        part.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        part.renameTo(to)
        to.parentFile?.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
    }
}
