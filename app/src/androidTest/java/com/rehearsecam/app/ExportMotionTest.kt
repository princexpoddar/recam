package com.rehearsecam.app

import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.rehearsecam.contracts.*
import com.rehearsecam.export.exportTake
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ExportMotionTest {
    @Test fun cropCrossesFromRedHalfToBlueHalfInBothAspects() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File.createTempFile("bars-", ".mp4",context.cacheDir)
        try {
            instrumentation.context.assets.open("reframe-bars.mp4").use { input ->
                file.outputStream().use(input::copyTo)
            }
            for (aspect in Aspect.entries) {
                val report = TakeReport(emptyMap(),emptyList(),null,"",100,1800,0f)
                val uri = runBlocking {
                    exportTake(context,Uri.fromFile(file),report,aspect) { _,w,h ->
                        val ratio = (if (aspect==Aspect.VERTICAL_9_16) 9f/16 else 16f/9)*h/w
                        listOf(CropKey(0,.25f,.5f,.4f*ratio,.4f,0f),
                            CropKey(1_500_000_000,.75f,.5f,.4f*ratio,.4f,4f))
                    }
                }
                val reader=MediaMetadataRetriever()
                try {
                    reader.setDataSource(context,uri)
                    fun centre(us: Long): Int {
                        val image=requireNotNull(reader.getFrameAtTime(us,MediaMetadataRetriever.OPTION_CLOSEST))
                        return try { image.getPixel(image.width/2,image.height/2) } finally { image.recycle() }
                    }
                    val early=centre(100_000)
                    val late=centre(1_400_000)
                    assertTrue("Early frame must centre the red half",Color.red(early)>Color.blue(early)+100)
                    assertTrue("Late frame must centre the blue half",Color.blue(late)>Color.red(late)+100)
                } finally { reader.release(); context.contentResolver.delete(uri,null,null) }
            }
        } finally { file.delete() }
    }
}
