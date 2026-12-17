package com.rehearsecam.perception

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.rehearsecam.contracts.*

private fun thumbnail(context: Context, uri: Uri) =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = minOf(1f, 640f / maxOf(info.size.width, info.size.height))
        decoder.setTargetSize((info.size.width*scale).toInt().coerceAtLeast(1), (info.size.height*scale).toInt().coerceAtLeast(1))
    }

/** Analyze saved images because switching to an extension can suspend preview analysis throughout a burst. */
fun measurePhotos(context: Context, photos: List<Uri>, zoom: Float, front: Boolean, product: Boolean = false, region: NormRect? = null): List<BurstFrame> {
    if (product) return photos.mapIndexed { index, uri ->
        val bitmap = thumbnail(context, uri)
        try {
            val box = region ?: NormRect(.15f,.15f,.85f,.85f)
            val w = bitmap.width; val h = bitmap.height
            val pixels = IntArray(w*h).also { bitmap.getPixels(it,0,w,0,0,w,h) }
            var n = 0; var energy = 0.0; var sum = 0.0; var clipped = 0
            fun luma(x: Int, y: Int): Int {
                val p = pixels[y*w+x]
                return (77*((p shr 16) and 255) + 150*((p shr 8) and 255) + 29*(p and 255)) shr 8
            }
            for (y in maxOf(1,(box.y0*h).toInt()) until minOf(h-1,(box.y1*h).toInt()) step 2)
                for (x in maxOf(1,(box.x0*w).toInt()) until minOf(w-1,(box.x1*w).toInt()) step 2) {
                    val v = luma(x,y)
                    val lap = luma(x-1,y)+luma(x+1,y)+luma(x,y-1)+luma(x,y+1)-4*v
                    energy += lap.toDouble()*lap; sum += v; n++
                    if (v >= 250) clipped++
                }
            val count = n.coerceAtLeast(1)
            val level = (sum/(count*255.0)).toFloat()
            BurstFrame(index, FrameObs(index.toLong(),zoom,front,null,null,emptyList(),null,
                LumaStats(level,null,level,null,null,clipped.toFloat()/count,0f), ChromaStats(null,null),
                (energy/count).toFloat(), ImuObs(0f,0f,0f,false),null,objectBox=region,objectLuma=level))
        } finally { bitmap.recycle() }
    }
    fun model(name: String) = BaseOptions.builder().setModelAssetPath("$name.task").build()
    val poseOptions = PoseLandmarker.PoseLandmarkerOptions.builder().setBaseOptions(model("pose")).build()
    val faceOptions = FaceLandmarker.FaceLandmarkerOptions.builder().setBaseOptions(model("face"))
        .setOutputFaceBlendshapes(true).build()
    PoseLandmarker.createFromOptions(context, poseOptions).use { poses ->
        FaceLandmarker.createFromOptions(context, faceOptions).use { faces ->
            return photos.mapIndexed { index, uri ->
                val bitmap = thumbnail(context, uri)
                try {
                    BitmapImageBuilder(bitmap).build().use { image ->
                        val pose = poses.detect(image).landmarks().firstOrNull()?.map { Lm(it.x(), it.y(), it.z(), it.visibility().orElse(1f)) }
                        val result = faces.detect(image)
                        val blends = result.faceBlendshapes().orElse(emptyList()).firstOrNull().orEmpty()
                        fun eye(name: String) = blends.find { it.categoryName() == name }?.let { 1f - it.score() }
                        val face = result.faceLandmarks().firstOrNull()?.let { points ->
                            FaceObs(NormRect(points.minOf { it.x() }, points.minOf { it.y() }, points.maxOf { it.x() }, points.maxOf { it.y() }),
                                eye("eyeBlinkLeft"), eye("eyeBlinkRight"))
                        }
                        val w = bitmap.width
                        val h = bitmap.height
                        val pixels = IntArray(w*h)
                        bitmap.getPixels(pixels,0,w,0,0,w,h)
                        fun y(i: Int): Int {
                            val rgb = pixels[i]
                            return (77*((rgb shr 16) and 255) + 150*((rgb shr 8) and 255) + 29*(rgb and 255)) shr 8
                        }
                        var count = 0
                        var total = 0L
                        var high = 0
                        var low = 0
                        var energy = 0.0
                        for (row in 1 until h-1 step 2) for (col in 1 until w-1 step 2) {
                            val i = row*w+col
                            val value = y(i)
                            val lap = y(i-1)+y(i+1)+y(i-w)+y(i+w)-4*value
                            total += value
                            energy += lap.toDouble()*lap
                            count++
                            if (value >= 250) high++
                            if (value <= 5) low++
                        }
                        val samples = count.coerceAtLeast(1)
                        val global = total/(255f*samples)
                        BurstFrame(index, FrameObs(index.toLong(),zoom,front,pose,null,emptyList(),face,
                            LumaStats(global,null,global,null,null,high.toFloat()/samples,low.toFloat()/samples),
                            ChromaStats(null,null),(energy/samples).toFloat(),ImuObs(0f,0f,0f,false),null))
                    }
                } finally { bitmap.recycle() }
            }
        }
    }
}
