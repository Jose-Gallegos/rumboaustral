package cl.bovinoapp.rumboaustral.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun getById(id: Long): Track?

    // Solo RECORDED: una ruta IMPORTED se crea siempre con endedAt ya fijado (ver
    // docs/areas-georreferenciadas-diseno.md §7, dependencia 1 de Track.source), pero el filtro
    // es una defensa explícita además de eso, para que nunca se la trate como una grabación cortada.
    @Query("SELECT * FROM tracks WHERE endedAt IS NULL AND source = 'RECORDED'")
    suspend fun getUnfinished(): List<Track>

    @Insert
    suspend fun insertTrack(track: Track): Long

    @Update
    suspend fun updateTrack(track: Track)

    @Query("UPDATE tracks SET name = :name WHERE id = :id")
    suspend fun renameTrack(id: Long, name: String)

    @Query("DELETE FROM tracks WHERE id = :id")
    suspend fun deleteTrack(id: Long)

    @Insert
    suspend fun insertTrackPoints(points: List<TrackPoint>)

    /** Inserta un `Track` nuevo junto con sus puntos en una sola transacción (ver `TracksRepository.importLine`). */
    @Transaction
    suspend fun insertTrackWithPoints(track: Track, points: List<TrackPoint>): Long {
        val trackId = insertTrack(track)
        if (points.isNotEmpty()) insertTrackPoints(points.map { it.copy(trackId = trackId) })
        return trackId
    }

    @Query("SELECT * FROM track_points WHERE trackId = :trackId ORDER BY sequence ASC")
    suspend fun getTrackPoints(trackId: Long): List<TrackPoint>
}
