package app.pippyplayer.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import java.util.Locale

internal data class Comparison(val bounds: Rect, val distance: Double)
internal data class SceneResult(val image: Bitmap, val summary: String, val passed: Boolean)
internal data class TestResult(val reference: Bitmap, val scenes: List<SceneResult>)

internal fun scenePassed(faces: List<Comparison>, slots: List<Rect>, expected: Rect?, threshold: Double): Boolean {
    fun Rect.containsFace(face: Comparison) = contains(face.bounds.centerX(), face.bounds.centerY())
    return faces.size == slots.size && slots.all { slot -> faces.count { slot.containsFace(it) } == 1 } &&
        faces.all { (it.distance <= threshold) == (expected?.containsFace(it) == true) }
}

internal class FaceTestRun(
    private val context: Context,
    private val run: FaceRun,
    private val detector: LandmarkDetector,
    private val encoder: FaceEncoder,
    private val threshold: Double
) {
    private fun photo(name: String) = context.assets.open("faces/$name.jpg").use { BitmapFactory.decodeStream(it)!! }

    private fun vector(image: Bitmap, face: FaceRegion): Embedding {
        val crop = run.stage("alignment") { alignedFace(image, face) }
        return run.stage("embedding") { encoder.encode(crop) }
    }

    fun execute(): TestResult {
        val reference = run.stage("reference photo") { photo("reference") }
        val detected = run.stage("reference detection") { detector.detect(reference) }
        run.log("Reference count=${detected.size} expected=1")
        if (detected.size != 1) return TestResult(reference, emptyList())
        val face = detected.single()
        val identity = vector(reference, face)
        return TestResult(reference, listOf(
            scene(identity, "Positive", listOf("left", "match", "right")),
            scene(identity, "Negative", listOf("left", "right"))
        ))
    }

    private fun scene(identity: Embedding, label: String, names: List<String>): SceneResult {
        val slots = names.indices.map { Rect(it * 320, 0, (it + 1) * 320, 420) }
        val image = run.stage("$label acquisition") {
            createBitmap(320 * names.size, 420).also { bitmap ->
                val canvas = Canvas(bitmap)
                names.forEachIndexed { i, name -> canvas.drawBitmap(photo(name), null, slots[i], null) }
            }
        }
        val regions = run.stage("$label detection") { detector.detect(image) }
        run.log("$label count=${regions.size} expected=${slots.size}")
        val faces = regions.map { region ->
            val candidate = vector(image, region)
            val distance = run.stage("comparison") { identity.distance(candidate) }
            run.log("distance=$distance threshold=$threshold match=${distance <= threshold}")
            Comparison(region.bounds, distance)
        }
        val expected = names.indexOf("match").takeIf { it >= 0 }?.let { slots[it] }
        val passed = scenePassed(faces, slots, expected, threshold)
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f }
        faces.forEach {
            paint.color = if (it.distance <= threshold) Color.GREEN else Color.WHITE
            canvas.drawRect(it.bounds, paint)
        }
        val distances = faces.joinToString(", ") { String.format(Locale.ROOT, "%.3f", it.distance) }
        val verdict = if (passed) "Pass" else "Fail"
        val summary = "$label  $verdict\nFaces ${faces.size}/${slots.size}" +
            if (faces.isEmpty()) "" else "\nDistances  $distances"
        run.log(summary)
        return SceneResult(image, summary, passed)
    }
}
