package com.rehearsecam.app

import android.content.Context
import com.rehearsecam.data.SessionArchive
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.Executors
import javax.inject.Inject

/** One FIFO preserves ordering across camera callbacks, file export, and session deletion. */
class ArchiveQueue @Inject constructor(@ApplicationContext context: Context) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private val archive by lazy { SessionArchive(context) }
    val error = MutableStateFlow<String?>(null)
    val history = MutableStateFlow(emptyList<com.rehearsecam.data.Session>())
    fun submit(block: SessionArchive.() -> Unit) {
        worker.execute {
            try { archive.block() }
            catch (e: Exception) { error.value = e.message ?: "Session storage failed" }
        }
    }
    val takesBySession = MutableStateFlow(emptyMap<String,List<com.rehearsecam.data.Take>>())
    val availableLogs = MutableStateFlow(emptySet<String>())
    val photosBySession = MutableStateFlow(emptyMap<String,List<com.rehearsecam.data.Photo>>())
    val bestTakeIds = MutableStateFlow(emptySet<String>())
    fun refresh(rank: (List<com.rehearsecam.contracts.TakeReport>) -> List<Int>) = submit {
        val rows = sessions()
        val groups = rows.associate { it.id to takes(it.id) }
        photosBySession.value = rows.associate { it.id to selectedPhotos(it.id) }
        bestTakeIds.value = groups.values.mapNotNull { takes ->
            val reviewed = takes.mapNotNull { take -> takeReview(take)?.let { take.id to it } }
            rank(reviewed.map { it.second }).firstOrNull()?.let { reviewed[it].first }
        }.toSet()
        availableLogs.value = groups.values.flatten().filter { hasTakeLog(it.id) }.map { it.id }.toSet()
        takesBySession.value = groups
        history.value = rows
    }
    override fun close() { submit { close() }; worker.shutdown() }
}
