package com.solstice.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.solstice.app.SolsticeApplication
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.data.db.MusicTrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Real-time Song History Listener across BitChord, Spotify, YouTube Music, Apple Music,
 * JioSaavn, Wynk, SoundCloud, and any active Android media notification.
 */
class SolsticeMediaListenerService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val musicPackages = setOf(
        "com.music.bitchord",
        "com.google.android.apps.youtube.music",
        "com.spotify.music",
        "app.revanced.android.apps.youtube.music",
        "com.zionhuang.music",
        "com.apple.android.music",
        "com.soundcloud.android",
        "com.amazon.mp3",
        "com.sec.android.app.music",
        "com.jio.media.jiobeats",
        "com.gaana",
        "com.bsbportal.music",
        "com.aspiro.tidal"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName.orEmpty()
        val extras = sbn.notification?.extras ?: return
        val isMediaStyle = sbn.notification.category == Notification.CATEGORY_TRANSPORT ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            pkg in musicPackages

        if (!isMediaStyle) return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val album = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank()) return

        val app = application as? SolsticeApplication ?: return
        val dao = app.database.dao()

        scope.launch {
            val latest = dao.getLatestTrack()
            if (latest != null && latest.title == title && latest.artist == artist &&
                System.currentTimeMillis() - latest.timestampMs < 180_000L
            ) {
                return@launch
            }

            val vibe = inferVibe(title, artist)
            val sourceLabel = friendlySourceName(pkg)
            dao.insertMusicTrack(
                MusicTrackEntity(
                    timestampMs = System.currentTimeMillis(),
                    title = title,
                    artist = artist.ifBlank { "Unknown Artist" },
                    album = album,
                    sourcePackage = sourceLabel,
                    inferredVibe = vibe
                )
            )
            dao.insertMemoryNode(
                MemoryNodeEntity(
                    timestampMs = System.currentTimeMillis(),
                    category = "SONG_HISTORY",
                    content = "Listened to \"$title\" by ${artist.ifBlank { "Unknown" }} on $sourceLabel (vibe: $vibe)",
                    tags = "music,$sourceLabel,$vibe",
                    importance = 5
                )
            )
        }
    }

    private fun friendlySourceName(pkg: String): String = when {
        pkg == "com.music.bitchord" -> "BitChord"
        pkg.contains("spotify") -> "Spotify"
        pkg.contains("youtube.music") -> "YouTube Music"
        pkg.contains("apple") -> "Apple Music"
        pkg.contains("soundcloud") -> "SoundCloud"
        pkg.contains("jiobeats") -> "JioSaavn"
        pkg.contains("gaana") -> "Gaana"
        pkg.contains("bsbportal") -> "Wynk"
        else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    companion object {
        fun inferVibe(title: String, artist: String): String {
            val text = "$title $artist".lowercase()
            return when {
                listOf("sad", "lonely", "cry", "rain", "midnight", "broken", "hurt", "empty", "miss", "tears", "ghost", "blue", "fade")
                    .any { text.contains(it) } -> "melancholic"
                listOf("lofi", "chill", "sunset", "calm", "ambient", "piano", "acoustic", "sleep", "soft", "breeze")
                    .any { text.contains(it) } -> "soothing"
                listOf("gym", "beast", "phonk", "power", "rise", "fire", "run", "hype", "pump", "thunder", "workout")
                    .any { text.contains(it) } -> "energizing"
                listOf("love", "heart", "sweet", "dream", "star", "baby", "darling", "forever", "kiss", "romance", "moon")
                    .any { text.contains(it) } -> "warm-romantic"
                else -> "reflective"
            }
        }
    }
}
