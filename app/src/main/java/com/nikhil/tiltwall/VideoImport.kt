package com.nikhil.tiltwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Turns a video into pictures the lock screen can play: up to six seconds, twelve a second, each
 * with the subject cut out so the clock can sit behind a moving person. All on the phone.
 * Everything here blocks, so call it off the main thread.
 */
object VideoImport {
    const val FPS = 12
    const val MAX_SECONDS = 6
    private const val MAX_SIDE = 1280

    /** Copies the first seconds of [uri] in as pictures. Returns the new id, or null if it would not open. */
    fun add(context: Context, store: Store, uri: Uri, progress: (Int, Int) -> Unit): String? {
        val id = "v${System.currentTimeMillis()}"
        val dir = store.videoDir(id)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
            val count = (min(ms, MAX_SECONDS * 1000L) * FPS / 1000).toInt().coerceIn(2, MAX_SECONDS * FPS)
            dir.mkdirs()
            var previous: Bitmap? = null
            for (i in 0 until count) {
                progress(i + 1, count)
                val raw = retriever.getFrameAtTime(i * 1_000_000L / FPS, MediaMetadataRetriever.OPTION_CLOSEST)
                val frame = raw?.let { fit(it) } ?: previous ?: return fail(dir)
                store.frameFile(id, i).outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                previous = frame
            }
            java.io.File(dir, "meta").writeText("$count $FPS")
            store.frameFile(id, 0).copyTo(store.photo(id), true)
            store.addVideo(id)
            return id
        } catch (e: Exception) {
            return fail(dir)
        } finally {
            retriever.release()
        }
    }

    private fun fail(dir: java.io.File): String? { dir.deleteRecursively(); return null }

    private fun fit(raw: Bitmap): Bitmap {
        val scale = min(1f, MAX_SIDE.toFloat() / max(raw.width, raw.height))
        if (scale >= 1f) return raw
        return Bitmap.createScaledBitmap(raw, (raw.width * scale).roundToInt(), (raw.height * scale).roundToInt(), true)
            .also { raw.recycle() }
    }

    /**
     * Cuts the subject out of every video picture that has none yet. Returns how many pictures
     * could not be done (no model yet, no internet the first time).
     */
    fun cutOut(context: Context, store: Store, progress: (Int, Int) -> Unit): Int {
        val todo = store.ids.filter { store.videoFrames(it) > 1 }.flatMap { id ->
            (0 until store.videoFrames(id)).filter { !store.frameCut(id, it).exists() }.map { id to it }
        }
        if (todo.isEmpty()) return 0
        val segmenter = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
        try {
            Tasks.await(ModuleInstall.getClient(context)
                .installModules(ModuleInstallRequest.newBuilder().addApi(segmenter).build()), 120, TimeUnit.SECONDS)
        } catch (e: Exception) {
            // Maybe the model is already there; the first picture will tell.
        }
        var done = 0
        for ((n, item) in todo.withIndex()) {
            val (id, i) = item
            progress(n + 1, todo.size)
            val cut = try {
                BitmapFactory.decodeFile(store.frameFile(id, i).path)?.let {
                    Tasks.await(segmenter.process(InputImage.fromBitmap(it, 0)), 30, TimeUnit.SECONDS).foregroundBitmap
                }
            } catch (e: Exception) { null }
            if (cut != null) {
                store.frameCut(id, i).outputStream().use { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }
                done++
            } else if (done == 0 && n >= 2) break  // nothing works yet: do not spend minutes on every picture
        }
        store.ids.filter { store.videoFrames(it) > 1 && store.frameCut(it, 0).exists() }
            .forEach { store.frameCut(it, 0).copyTo(store.cutout(it), true) }
        return todo.size - done
    }
}
