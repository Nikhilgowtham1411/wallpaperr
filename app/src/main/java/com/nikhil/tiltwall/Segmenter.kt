package com.nikhil.tiltwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions

/** Cuts the subject out of each photo, on the phone. Google Play services downloads the model once. */
class Segmenter(private val context: Context, private val store: Store) {
    private val segmenter = SubjectSegmentation.getClient(
        SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())

    /** done(number of photos that failed) */
    fun run(done: (Int) -> Unit) {
        ModuleInstall.getClient(context)
            .installModules(ModuleInstallRequest.newBuilder().addApi(segmenter).build())
            .addOnCompleteListener { next(store.ids.filter { !store.cutout(it).exists() }, 0, done) }
    }

    private fun next(left: List<String>, failed: Int, done: (Int) -> Unit) {
        val id = left.firstOrNull() ?: return done(failed)
        val bitmap = BitmapFactory.decodeFile(store.photo(id).path) ?: return next(left.drop(1), failed + 1, done)
        segmenter.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                val cut = result.foregroundBitmap
                if (cut != null && store.photo(id).exists()) {
                    store.cutout(id).outputStream().use { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                next(left.drop(1), if (cut == null) failed + 1 else failed, done)
            }
            .addOnFailureListener { next(left.drop(1), failed + 1, done) }
    }
}
