package com.rehearsecam.app

import android.content.ContentValues
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.rehearsecam.contracts.*
import com.rehearsecam.data.SessionArchive
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class TakeLogTest {
    @Test fun eachTakeUsesItsOwnVideoClockAndExcludesRehearsal() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val device = DeviceProfile(1f,2f,4f,5f,640,.3f,-2,2,emptySet(),false)
        val decision = FrameDecision(emptyList(),emptyList(),emptyList(),false,null,NormRect(0f,0f,1f,1f))
        val obs = FrameObs(90_000_000_000L,1f,false,null,null,emptyList(),null,
            LumaStats(.5f,null,.5f,null,null,0f,0f),ChromaStats(null,null),1f,ImuObs(0f,0f,0f,false),null)
        val report = TakeReport(emptyMap(),emptyList(),null,"",0,4000,0f)
        SessionArchive(context).use { archive ->
            try {
                archive.open(id,ShotSpec(Profile.DANCE,emptyList(),emptyMap(),true),device)
                repeat(2) { index ->
                    archive.frame(obs,decision)
                    archive.beginTake()
                    val start = obs.tNanos + (index+1)*10_000_000_000L
                    val offset = 200_000_000L
                    archive.frame(obs.copy(tNanos=start),decision,offset)
                    archive.frame(obs.copy(tNanos=start+3_000_000_000L-offset),decision,3_000_000_000L)
                    archive.frame(obs.copy(tNanos=start+5_000_000_000L),decision,5_000_000_000L)
                    val uri = requireNotNull(context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME,"take-log-$id-$index.mp4")
                            put(MediaStore.MediaColumns.MIME_TYPE,"video/mp4")
                            put(MediaStore.MediaColumns.RELATIVE_PATH,"Movies/Solake/")
                        }))
                    archive.endTake(uri,report,4000)
                }
                val takes = archive.takes(id)
                assertEquals(2,takes.size)
                for (take in takes) {
                    val file = File(context.filesDir,"observations/${take.id}.jsonl")
                    assertEquals(listOf(200_000_000L,3_000_000_000L),ContractJson.decodeLines(file.readText()).map { it.tNanos })
                }
            } finally { archive.delete(id) }
        }
    }
}
