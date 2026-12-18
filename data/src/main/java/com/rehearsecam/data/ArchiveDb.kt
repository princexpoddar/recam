package com.rehearsecam.data

import androidx.room.*

@Entity data class Session(@PrimaryKey val id: String, val createdAt: Long, val profile: String,
    val shotSpecJson: String, val deviceProfileJson: String)
@Entity(indices = [Index("sessionId")]) data class Take(@PrimaryKey val id: String,
    val sessionId: String, val mediaUri: String?, val durationMs: Long, val inMs: Long, val outMs: Long, val takeScore: Float)
@Entity data class RehearsalPlan(@PrimaryKey val sessionId: String, val envelopeJson: String?, val zoom: Float,
    val distanceDeltaM: Float, val shiftM: Float, val verified: Boolean)
@Entity(primaryKeys = ["takeId", "tMs"]) data class MetricSample(val takeId: String, val tMs: Long,
    val visibleRatio: Float?, val faceLuma: Float?, val chromaCb: Float?, val chromaCr: Float?, val sharpness: Float,
    val rollDeg: Float, val subjectCx: Float?, val subjectCy: Float?, val subjectH: Float?, val rmsDb: Float?, val flags: String)
@Entity(indices = [Index("takeId")]) data class Event(@PrimaryKey(autoGenerate = true) val id: Long = 0,
    val takeId: String, val tStartMs: Long, val tEndMs: Long, val code: String, val part: String?, val severity: String,
    val detailJson: String)
@Entity(indices = [Index("sessionId")]) data class Photo(@PrimaryKey val id: String, val sessionId: String,
    val uri: String, val mode: String, val zoom: Float, val qualityScore: Float?, val reasonsJson: String?)
@Entity data class Report(@PrimaryKey val takeId: String, val scoresJson: String, val recommendation: String,
    val summaryText: String?)

@Dao interface ArchiveDao {
    @Upsert fun session(row: Session)
    @Query("UPDATE Session SET profile=:profile, shotSpecJson=:spec, deviceProfileJson=:device WHERE id=:id")
    fun updateConfig(id: String, profile: String, spec: String, device: String)
    @Upsert fun take(row: Take)
    @Query("SELECT * FROM Take WHERE sessionId=:session AND mediaUri=:uri LIMIT 1") fun recorded(session: String,uri: String): Take?
    @Query("DELETE FROM Event WHERE takeId=:takeId") fun clearTakeEvents(takeId: String)
    @Query("UPDATE MetricSample SET rmsDb=:db WHERE takeId=:takeId AND tMs=:ms") fun audio(takeId: String,ms: Long,db: Float)
    @Query("DELETE FROM Take WHERE id=:id AND mediaUri IS NULL") fun discardTake(id: String)
    @Query("DELETE FROM MetricSample WHERE takeId=:id AND tMs>:duration") fun trimMetrics(id: String, duration: Long)
    @Query("DELETE FROM MetricSample WHERE takeId=:id") fun discardMetrics(id: String)
    @Upsert fun plan(row: RehearsalPlan)
    @Upsert fun metric(row: MetricSample)
    @Insert fun event(row: Event)
    @Query("SELECT * FROM Photo WHERE sessionId=:id AND (qualityScore IS NOT NULL OR reasonsJson IS NOT NULL) ORDER BY rowid DESC")
    fun selectedPhotos(id: String): List<Photo>
    @Query("SELECT * FROM Event WHERE takeId=:takeId ORDER BY tStartMs") fun issues(takeId: String): List<Event>
    @Query("SELECT * FROM Report WHERE takeId=:takeId") fun takeReport(takeId: String): Report?
    @Upsert fun photo(row: Photo)
    @Query("UPDATE Photo SET qualityScore=:score,reasonsJson=:reason WHERE uri=:uri")
    fun rankPhoto(uri: String, score: Float?, reason: String)
    @Upsert fun report(row: Report)
    @Query("SELECT * FROM Take WHERE sessionId=:session AND mediaUri IS NOT NULL ORDER BY rowid") fun takes(session: String): List<Take>
    @Query("SELECT * FROM Session ORDER BY createdAt DESC") fun sessions(): List<Session>
    @Query("SELECT mediaUri FROM Take WHERE sessionId=:id AND mediaUri IS NOT NULL UNION ALL SELECT uri FROM Photo WHERE sessionId=:id")
    fun media(id: String): List<String>
    @Query("DELETE FROM Event WHERE takeId IN (SELECT id FROM Take WHERE sessionId=:id)") fun clearEvents(id: String)
    @Query("DELETE FROM MetricSample WHERE takeId IN (SELECT id FROM Take WHERE sessionId=:id)") fun clearMetrics(id: String)
    @Query("DELETE FROM Report WHERE takeId IN (SELECT id FROM Take WHERE sessionId=:id)") fun clearReports(id: String)
    @Query("DELETE FROM Take WHERE sessionId=:id") fun clearTakes(id: String)
    @Query("DELETE FROM RehearsalPlan WHERE sessionId=:id") fun clearPlans(id: String)
    @Query("DELETE FROM Photo WHERE sessionId=:id") fun clearPhotos(id: String)
    @Query("DELETE FROM Session WHERE id=:id") fun clearSession(id: String)
    @Transaction fun deleteSession(id: String) {
        clearEvents(id); clearMetrics(id); clearReports(id); clearTakes(id)
        clearPlans(id); clearPhotos(id); clearSession(id)
    }
}

@Database(entities = [Session::class, Take::class, RehearsalPlan::class, MetricSample::class, Event::class,
    Photo::class, Report::class], version = 1, exportSchema = false)
abstract class ArchiveDb : RoomDatabase() { abstract fun archive(): ArchiveDao }
