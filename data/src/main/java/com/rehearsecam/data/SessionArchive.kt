package com.rehearsecam.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import com.rehearsecam.contracts.*
import kotlinx.serialization.encodeToString
import java.io.BufferedWriter
import java.io.File
import java.util.UUID

/** Called in order from one I/O dispatcher. Log lines and MediaStore references survive process restart. */
class SessionArchive(private val context: Context) : AutoCloseable {
    private val db = Room.databaseBuilder(context, ArchiveDb::class.java, "sessions.db").build()
    private val dao = db.archive()
    private val directory = File(context.filesDir, "observations").apply { mkdirs() }
    private var writer: BufferedWriter? = null
    private var current: String? = null
    private var take: Take? = null
    private var firstFrame: Long? = null
    private var takeWriter: BufferedWriter? = null
    private var lastTakeNs = 0L
    private var pending = 0

    fun open(id: String, spec: ShotSpec, device: DeviceProfile) {
        if (current != id) {
            finish()
            dao.session(Session(id, System.currentTimeMillis(), spec.profile.name,
                ContractJson.json.encodeToString(spec), ContractJson.json.encodeToString(device)))
            writer = file(id).bufferedWriter()
            current = id
        } else {
            dao.updateConfig(id,spec.profile.name,ContractJson.json.encodeToString(spec),ContractJson.json.encodeToString(device))
        }
    }
    fun beginTake() {
        val session = current ?: return
        take = Take(UUID.randomUUID().toString(), session, null, 0, 0, 0, 0f).also(dao::take)
        firstFrame = null
        lastTakeNs = 0L
        takeWriter = file(requireNotNull(take).id).bufferedWriter()
    }
    fun frame(obs: FrameObs, decision: FrameDecision, videoTimeNs: Long? = null) {
        val log = writer ?: return
        log.appendLine(ContractJson.encodeFrame(obs))
        if (++pending >= 15) { log.flush(); pending = 0 }
        val id = take?.id ?: return
        if (videoTimeNs != null) {
            if (videoTimeNs < 0L) return
            lastTakeNs = maxOf(lastTakeNs, videoTimeNs)
            takeWriter?.appendLine(ContractJson.encodeFrame(obs.copy(tNanos = videoTimeNs)))
        }
        val start = firstFrame ?: obs.tNanos.also { firstFrame = it }
        val ms = (videoTimeNs ?: (obs.tNanos-start))/1_000_000
        val box = decision.envelope
        dao.metric(MetricSample(id, ms, obs.pose?.takeIf { it.isNotEmpty() }?.let { points ->
            points.count { it.visibility >= .4f && it.x in 0f..1f && it.y in 0f..1f }.toFloat()/points.size
        }, obs.luma.face, obs.chroma.faceCb, obs.chroma.faceCr, obs.sharpness, obs.imu.rollDeg,
            box?.let { (it.x0+it.x1)/2 }, box?.let { (it.y0+it.y1)/2 }, box?.let { it.y1-it.y0 },
            obs.audio?.rmsDb, decision.findings.joinToString(",") { it.code }))
    }
    fun discardUnfinishedTake() {
        val row = take ?: return
        takeWriter?.close()
        takeWriter = null
        file(row.id).delete()
        db.runInTransaction { dao.discardMetrics(row.id); dao.discardTake(row.id) }
        take = null
        firstFrame = null
    }
    fun endTake(uri: Uri, report: TakeReport, durationMs: Long) {
        val row = take ?: return
        takeWriter?.close()
        takeWriter = null
        // CameraX can deliver analysis frames after the encoder has written its last frame.
        if (lastTakeNs > durationMs * 1_000_000L) {
            val path = file(row.id)
            val temp = File.createTempFile("trim-", ".jsonl", directory)
            try {
                temp.bufferedWriter().use { out ->
                    path.forEachLine { line ->
                        val frame = ContractJson.json.decodeFromString(FrameObs.serializer(), line)
                        if (frame.tNanos in 0L..durationMs * 1_000_000L) out.appendLine(line)
                    }
                }
                android.system.Os.rename(temp.absolutePath, path.absolutePath)
            } finally { temp.delete() }
        }
        db.runInTransaction {
            dao.trimMetrics(row.id, durationMs)
            dao.take(row.copy(mediaUri = uri.toString(), durationMs = durationMs, inMs = report.inMs,
                outMs = report.outMs, takeScore = report.takeScore))
            dao.report(Report(row.id, ContractJson.json.encodeToString(report.scores), report.recommendation, null))
            report.issues.forEach { dao.event(Event(takeId = row.id, tStartMs = it.startMs, tEndMs = it.endMs,
                code = it.code, part = it.part, severity = it.severity.name, detailJson = "{}")) }
        }
        take = null
        writer?.flush()
    }
    fun reviseAudio(session: String, uri: Uri, frames: List<FrameObs>, report: TakeReport, offsetNs: Long = 0) {
        val row = dao.recorded(session,uri.toString()) ?: return
        if (frames.isEmpty()) return
        val takeFile = file(row.id)
        if (takeFile.exists()) {
            val tempTake = File.createTempFile("capture-", ".jsonl",directory)
            try {
                tempTake.bufferedWriter().use { out ->
                    frames.forEach { f ->
                        val time = offsetNs + f.tNanos - frames.first().tNanos
                        if (time in 0L..row.durationMs * 1_000_000L) out.appendLine(ContractJson.encodeFrame(f.copy(tNanos = time)))
                    }
                }
                android.system.Os.rename(tempTake.absolutePath,takeFile.absolutePath)
            } finally { tempTake.delete() }
        }
        val updates = frames.associateBy { it.tNanos }
        val path = file(session)
        val temp = File.createTempFile("audio-", ".jsonl",directory)
        val open = current == session
        try {
            if (open) writer?.close()
            temp.bufferedWriter().use { out ->
                path.forEachLine { line ->
                    val frame = ContractJson.json.decodeFromString(FrameObs.serializer(),line)
                    out.appendLine(updates[frame.tNanos]?.let(ContractJson::encodeFrame) ?: line)
                }
            }
            android.system.Os.rename(temp.absolutePath,path.absolutePath)
        } finally {
            temp.delete()
            if (open) writer = path.outputStreamAppend()
        }
        db.runInTransaction {
            dao.take(row.copy(inMs=report.inMs,outMs=report.outMs,takeScore=report.takeScore))
            dao.report(Report(row.id,ContractJson.json.encodeToString(report.scores),report.recommendation,null))
            dao.clearTakeEvents(row.id)
            report.issues.forEach { dao.event(Event(takeId=row.id,tStartMs=it.startMs,tEndMs=it.endMs,code=it.code,
                part=it.part,severity=it.severity.name,detailJson="{}")) }
            frames.forEach { f -> f.audio?.let { dao.audio(row.id,(offsetNs+f.tNanos-frames.first().tNanos)/1_000_000,it.rmsDb) } }
        }
    }
    private fun File.outputStreamAppend() = java.io.FileOutputStream(this,true).bufferedWriter()
    fun plan(plan: FramingPlan, envelope: NormRect?, verified: Boolean) {
        val id = current ?: return
        dao.plan(RehearsalPlan(id, envelope?.let { ContractJson.json.encodeToString(it) }, plan.zoom,
            plan.stepBackM, plan.shiftRightM, verified))
    }
    fun photo(uri: Uri, mode: CaptureMode, zoom: Float) {
        val id = current ?: return
        dao.photo(Photo(UUID.randomUUID().toString(), id, uri.toString(), mode.name, zoom, null, null))
    }
    fun labelPhoto(uri: Uri, label: String) = dao.rankPhoto(uri.toString(),null,ContractJson.json.encodeToString(listOf(label)))
    fun rankPhoto(uri: Uri, rank: RankedPhoto) = dao.rankPhoto(uri.toString(),rank.score,ContractJson.json.encodeToString(listOf(rank.reason)))
    fun selectedPhotos(session: String) = dao.selectedPhotos(session)
    fun takeReview(take: Take): TakeReport? {
        val report = dao.takeReport(take.id) ?: return null
        val scores = ContractJson.json.decodeFromString<Map<String,Float>>(report.scoresJson)
        if (scores.isEmpty()) return null
        val issues = dao.issues(take.id).map { Issue(it.tStartMs,it.tEndMs,it.code,it.part,Priority.valueOf(it.severity)) }
        return TakeReport(scores,issues,null,report.recommendation,take.inMs,take.outMs,take.takeScore)
    }
    fun takes(session: String) = dao.takes(session)
    fun hasTakeLog(id: String) = file(id).exists()
    fun sessions() = dao.sessions()
    private fun file(id: String) = File(directory, "${UUID.fromString(id)}.jsonl")
    fun export(id: String, destination: Uri) {
        writer?.flush()
        requireNotNull(context.contentResolver.openOutputStream(destination, "wt")).use { out ->
            file(id).inputStream().use { it.copyTo(out) }
        }
    }
    fun delete(id: String) {
        if (id == current) finish()
        dao.media(id).forEach { context.contentResolver.delete(Uri.parse(it), null, null) }
        dao.takes(id).forEach { val path = file(it.id); check(!path.exists() || path.delete()) }
        val log = file(id)
        check(!log.exists() || log.delete()) { "Cannot delete observation log" }
        dao.deleteSession(id)
    }
    fun finish() {
        if (take != null) discardUnfinishedTake()
        writer?.close(); writer = null; current = null; firstFrame = null; pending = 0
    }
    override fun close() { finish(); db.close() }
}
