package com.rehearsecam.perception

import androidx.camera.core.ImageProxy
import com.rehearsecam.contracts.*

internal data class Quality(val luma: LumaStats, val chroma: ChromaStats, val sharpness: Float, val contrast: Float,
    val handContrast: Float?)

/** Samples the YUV planes before conversion. ROI input uses upright, unmirrored crop coordinates. */
internal fun quality(image: ImageProxy, face: NormRect?, subject: NormRect?, palms: List<NormRect> = emptyList()): Quality {
    val crop = image.cropRect
    val rotation = image.imageInfo.rotationDegrees
    val planes = image.planes
    val buffers = planes.map { it.buffer.duplicate() }
    fun sample(i: Int, x: Int, y: Int): Int {
        val index = buffers[i].position() + y * planes[i].rowStride + x * planes[i].pixelStride
        return buffers[i].get(index).toInt() and 255
    }
    fun inside(x: Float, y: Float, box: NormRect?) = box != null && x in box.x0..box.x1 && y in box.y0..box.y1
    var total = 0; var count = 0; var high = 0; var low = 0; var squares = 0.0
    var palmSum = 0; var palmCount = 0; var backgroundSum = 0; var backgroundCount = 0
    var faceSum = 0; var faceCount = 0; var leftSum = 0; var leftCount = 0; var cb = 0; var cr = 0
    var lapSum = 0.0; var lapSquares = 0.0; var lapCount = 0
    for (y in crop.top + 1 until crop.bottom - 1 step 4) for (x in crop.left + 1 until crop.right - 1 step 4) {
        val u = (x - crop.left + .5f) / crop.width()
        val v = (y - crop.top + .5f) / crop.height()
        val px = when (rotation) { 90 -> 1-v; 180 -> 1-u; 270 -> v; else -> u }
        val py = when (rotation) { 90 -> u; 180 -> 1-v; 270 -> 1-u; else -> v }
        val value = sample(0,x,y)
        count++; total += value; squares += value.toDouble()*value
        if (palms.isNotEmpty()) {
            if (palms.any { inside(px,py,it) }) { palmSum += value; palmCount++ }
            else if (!inside(px,py,subject)) { backgroundSum += value; backgroundCount++ }
        }
        if (value >= 250) high++
        if (value <= 5) low++
        if (inside(px,py,face)) {
            faceCount++; faceSum += value
            cb += sample(1,x/2,y/2); cr += sample(2,x/2,y/2)
            if (px < (face!!.x0 + face.x1)/2) { leftCount++; leftSum += value }
        }
        if (subject == null || inside(px,py,subject)) {
            val lap = sample(0,x-1,y) + sample(0,x+1,y) + sample(0,x,y-1) + sample(0,x,y+1) - 4*value
            lapSum += lap; lapSquares += lap.toDouble()*lap; lapCount++
        }
    }
    fun mean(sum: Int, n: Int) = if (n > 0) sum / (255f*n) else null
    val global = mean(total,count) ?: 0f
    val luma = LumaStats(global, mean(faceSum,faceCount), mean(total-faceSum,count-faceCount) ?: global,
        mean(leftSum,leftCount), mean(faceSum-leftSum,faceCount-leftCount), high.toFloat()/count.coerceAtLeast(1),
        low.toFloat()/count.coerceAtLeast(1))
    val avgLap = lapSum / lapCount.coerceAtLeast(1)
    val sharpness = (lapSquares/lapCount.coerceAtLeast(1) - avgLap*avgLap).coerceAtLeast(0.0)
    val contrast = kotlin.math.sqrt((squares/count.coerceAtLeast(1)/(255.0*255) - global*global).coerceAtLeast(0.0))
    fun chroma(sum: Int) = if (faceCount > 0) (sum.toFloat()/faceCount-128f)/255f else null
    val handContrast = if (palmCount > 4 && backgroundCount > 4)
        kotlin.math.abs(palmSum.toFloat()/palmCount - backgroundSum.toFloat()/backgroundCount)/255f else null
    return Quality(luma, ChromaStats(chroma(cb), chroma(cr)), sharpness.toFloat(),contrast.toFloat(),handContrast)
}
