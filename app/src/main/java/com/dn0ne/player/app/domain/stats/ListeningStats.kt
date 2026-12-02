package com.dn0ne.player.app.domain.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One listening session of a track. */
data class ListenEvent(
    val uri: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val startedAt: Long,
    val listenedMs: Long,
    /** Listened long enough to count as a play. */
    val counted: Boolean,
    /** Listened (almost) all the way through. */
    val completed: Boolean,
)

/** A song that has been listened to all the way through at least once. */
data class Unlock(
    val uri: String,
    val title: String?,
    val artist: String?,
    val unlockedAt: Long,
)

data class Streak(
    val current: Int = 0,
    val best: Int = 0,
    val listenedToday: Boolean = false,
    /** Oldest first, ending today. */
    val lastSevenDays: List<Boolean> = List(7) { false },
)

data class ListeningStats(
    val playCounts: Map<String, Int> = emptyMap(),
    val unlocks: Map<String, Unlock> = emptyMap(),
    val streak: Streak = Streak(),
    val totalListenedMs: Long = 0,
    val listenedThisWeekMs: Long = 0,
    val events: List<ListenEvent> = emptyList(),
)

object StatsCalculator {
    /** A day counts towards the streak after a minute of listening. */
    private const val STREAK_DAY_MIN_MS = 60_000L

    fun calculate(
        events: List<ListenEvent>,
        unlocks: List<Unlock>,
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone),
    ): ListeningStats {
        val playCounts = HashMap<String, Int>()
        val msPerDay = HashMap<LocalDate, Long>()
        var total = 0L
        val weekStart = today.minusDays(6)
        var week = 0L

        events.forEach { event ->
            if (event.counted) playCounts[event.uri] = (playCounts[event.uri] ?: 0) + 1
            val day = Instant.ofEpochMilli(event.startedAt).atZone(zone).toLocalDate()
            msPerDay[day] = (msPerDay[day] ?: 0L) + event.listenedMs
            total += event.listenedMs
            if (!day.isBefore(weekStart)) week += event.listenedMs
        }

        val activeDays = msPerDay.filterValues { it >= STREAK_DAY_MIN_MS }.keys
        return ListeningStats(
            playCounts = playCounts,
            unlocks = unlocks.associateBy { it.uri },
            streak = streak(activeDays, today),
            totalListenedMs = total,
            listenedThisWeekMs = week,
            events = events,
        )
    }

    fun streak(activeDays: Set<LocalDate>, today: LocalDate): Streak {
        val listenedToday = today in activeDays
        // A streak is still alive today if yesterday was active
        var day = if (listenedToday) today else today.minusDays(1)
        var current = 0
        while (day in activeDays) {
            current++
            day = day.minusDays(1)
        }

        var best = 0
        var run = 0
        var previous: LocalDate? = null
        activeDays.sorted().forEach { d ->
            run = if (previous != null && previous!!.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            previous = d
        }

        return Streak(
            current = current,
            best = maxOf(best, current),
            listenedToday = listenedToday,
            lastSevenDays = (6 downTo 0).map { today.minusDays(it.toLong()) in activeDays },
        )
    }

    /** Most played track uris, most played first. */
    fun topTracks(stats: ListeningStats, limit: Int): List<Pair<String, Int>> =
        stats.playCounts.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key to it.value }

    fun wrapped(stats: ListeningStats, year: Int, zone: ZoneId = ZoneId.systemDefault()): WrappedData {
        val yearEvents = stats.events.filter {
            Instant.ofEpochMilli(it.startedAt).atZone(zone).year == year
        }
        val counts = HashMap<String, Int>()
        val artistMs = HashMap<String, Long>()
        val activeDays = HashMap<LocalDate, Long>()
        yearEvents.forEach { e ->
            if (e.counted) counts[e.uri] = (counts[e.uri] ?: 0) + 1
            e.artist?.takeIf { it.isNotBlank() }?.let {
                artistMs[it] = (artistMs[it] ?: 0L) + e.listenedMs
            }
            val day = Instant.ofEpochMilli(e.startedAt).atZone(zone).toLocalDate()
            activeDays[day] = (activeDays[day] ?: 0L) + e.listenedMs
        }
        val bestStreak = streak(
            activeDays.filterValues { it >= STREAK_DAY_MIN_MS }.keys,
            LocalDate.of(year, 12, 31)
        ).best

        return WrappedData(
            year = year,
            minutes = yearEvents.sumOf { it.listenedMs } / 60_000,
            plays = counts.values.sum(),
            distinctTracks = counts.size,
            topTracks = counts.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
            topArtists = artistMs.entries.sortedByDescending { it.value }.take(3)
                .map { it.key to (it.value / 60_000) },
            bestStreak = bestStreak,
            unlocks = stats.unlocks.values.count {
                Instant.ofEpochMilli(it.unlockedAt).atZone(zone).year == year
            },
        )
    }
}

data class WrappedData(
    val year: Int,
    val minutes: Long,
    val plays: Int,
    val distinctTracks: Int,
    /** uri to play count */
    val topTracks: List<Pair<String, Int>>,
    /** artist to minutes */
    val topArtists: List<Pair<String, Long>>,
    val bestStreak: Int,
    val unlocks: Int,
)
