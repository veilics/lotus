package com.dn0ne.player.app.data.stats

import com.dn0ne.player.app.domain.stats.ListenEvent
import com.dn0ne.player.app.domain.stats.Unlock
import io.realm.kotlin.Realm
import io.realm.kotlin.RealmConfiguration
import io.realm.kotlin.UpdatePolicy
import io.realm.kotlin.ext.query
import io.realm.kotlin.types.RealmObject
import io.realm.kotlin.types.annotations.PrimaryKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Listening history, kept in its own Realm file so the main database
 * (playlists, lyrics) doesn't need a schema migration.
 */
class StatsRepository {
    private val realm: Realm by lazy {
        Realm.open(
            RealmConfiguration.Builder(
                schema = setOf(ListenEventEntity::class, UnlockEntity::class)
            )
                .name("listening-stats.realm")
                .build()
        )
    }

    fun events(): Flow<List<ListenEvent>> =
        realm.query<ListenEventEntity>().asFlow().map { change -> change.list.map { it.toDomain() } }

    fun unlocks(): Flow<List<Unlock>> =
        realm.query<UnlockEntity>().asFlow().map { change -> change.list.map { it.toDomain() } }

    suspend fun record(event: ListenEvent) {
        realm.write {
            copyToRealm(ListenEventEntity().apply {
                id = UUID.randomUUID().toString()
                uri = event.uri
                title = event.title
                artist = event.artist
                album = event.album
                startedAt = event.startedAt
                listenedMs = event.listenedMs
                counted = event.counted
                completed = event.completed
            })

            if (event.completed && query<UnlockEntity>("uri = $0", event.uri).first().find() == null) {
                copyToRealm(UnlockEntity().apply {
                    uri = event.uri
                    title = event.title
                    artist = event.artist
                    unlockedAt = System.currentTimeMillis()
                }, updatePolicy = UpdatePolicy.ALL)
            }
        }
    }
}

class ListenEventEntity : RealmObject {
    @PrimaryKey
    var id: String = ""
    var uri: String = ""
    var title: String? = null
    var artist: String? = null
    var album: String? = null
    var startedAt: Long = 0
    var listenedMs: Long = 0
    var counted: Boolean = false
    var completed: Boolean = false

    fun toDomain() = ListenEvent(
        uri = uri,
        title = title,
        artist = artist,
        album = album,
        startedAt = startedAt,
        listenedMs = listenedMs,
        counted = counted,
        completed = completed,
    )
}

class UnlockEntity : RealmObject {
    @PrimaryKey
    var uri: String = ""
    var title: String? = null
    var artist: String? = null
    var unlockedAt: Long = 0

    fun toDomain() = Unlock(uri = uri, title = title, artist = artist, unlockedAt = unlockedAt)
}
