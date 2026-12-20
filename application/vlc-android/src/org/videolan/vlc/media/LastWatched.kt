package org.videolan.vlc.media

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import android.widget.TextView
import androidx.core.content.edit
import org.videolan.medialibrary.interfaces.media.MediaWrapper
import org.videolan.resources.AppContextProvider
import org.videolan.tools.KEY_INCOGNITO
import org.videolan.tools.PLAYBACK_HISTORY
import org.videolan.tools.Settings
import org.videolan.vlc.R
import java.util.UUID

/** Store one video per source, independently of VLC's playback position. */
internal object LastWatched {
    private const val SLEEP_FRIENDLY = "sleep_friendly_playback"
    val sleepFriendly get() = settings.getBoolean(SLEEP_FRIENDLY, true)

    private const val LIBRARY = "library"
    private val settings by lazy { Settings.getInstance(AppContextProvider.appContext) }
    private val markers by lazy {
        AppContextProvider.appContext.getSharedPreferences("last_watched_videos", Context.MODE_PRIVATE)
    }

    private fun enabled() = !settings.getBoolean(KEY_INCOGNITO, false) &&
        settings.getBoolean(PLAYBACK_HISTORY, true)

    // Keep file names and network credentials out of the preference file.
    private fun id(value: String) = UUID.nameUUIDFromBytes(value.toByteArray()).toString()
    private fun path(media: MediaWrapper) = media.uri.buildUpon().fragment(null).build().toString()
    private fun folder(path: String) = "folder:" + id(path.substringBefore('?').substringBeforeLast('/'))
    private fun playlist(id: Long) = "playlist:$id"

    private fun source(path: String, playlistId: Long?) = playlistId?.let(::playlist) ?: folder(path)

    fun record(media: MediaWrapper, playlistId: Long?, time: Long = 0, length: Long = 0) {
        if (!enabled() || media.type != MediaWrapper.TYPE_VIDEO) return
        val path = path(media)
        val video = id(path)
        val position = if (time > 0 && (length <= 0 || time < length)) time else 0L
        markers.edit {
            for (key in listOf(LIBRARY, source(path, playlistId))) {
                putString(key, video)
                putLong("$key.time", position)
                putLong("$key.length", length)
            }
        }
    }

    fun resumeTime(media: MediaWrapper, playlistId: Long?, fromLibrary: Boolean): Long {
        if (!sleepFriendly || !enabled() || media.type != MediaWrapper.TYPE_VIDEO) return 0L
        val path = path(media)
        val key = if (fromLibrary) LIBRARY else source(path, playlistId)
        return if (markers.getString(key, null) == id(path)) markers.getLong("$key.time", 0L) else 0L
    }

    fun clear() {
        markers.edit { clear() }
    }

    fun forget(media: MediaWrapper) {
        val video = id(path(media))
        markers.edit {
            markers.all.forEach { (key, value) ->
                if (value == video) {
                    remove(key)
                    remove("$key.time")
                    remove("$key.length")
                }
            }
        }
    }

    // A library row may stay attached while the player is open. Refresh it on
    // changes as well as on bind, and restore the themed color for recycled rows.
    class Title(private val view: TextView) : View.OnAttachStateChangeListener,
        SharedPreferences.OnSharedPreferenceChangeListener {
        private val normal = view.textColors
        private var key: String? = null
        private var video: String? = null

        init {
            view.addOnAttachStateChangeListener(this)
            if (view.isAttachedToWindow) onViewAttachedToWindow(view)
        }

        private var progress: ((Int?, Int) -> Unit)? = null

        // null restores VLC's normal progress. Zero hides progress for unmarked videos.
        fun bind(media: MediaWrapper?, playlistId: Long? = null, library: Boolean = false,
                 onProgress: ((Int?, Int) -> Unit)? = null) {
            progress = onProgress
            val path = media?.takeIf { it.type == MediaWrapper.TYPE_VIDEO }?.let(::path)
            key = when {
                path == null -> null
                playlistId != null -> playlist(playlistId)
                library -> LIBRARY
                else -> folder(path)
            }
            video = path?.let(::id)
            refresh()
        }

        private fun refresh() {
            val source = key
            val marked = source != null && enabled() && markers.getString(source, null) == video
            if (marked) view.setTextColor(view.context.getColor(R.color.orange500))
            else view.setTextColor(normal)
            if (source != null && sleepFriendly) {
                val time = if (marked) markers.getLong("$source.time", 0L) else 0L
                val length = if (marked) markers.getLong("$source.length", 0L) else 0L
                progress?.invoke(time.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                    length.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
            } else progress?.invoke(null, 0)
        }

        override fun onViewAttachedToWindow(v: View) {
            markers.registerOnSharedPreferenceChangeListener(this)
            settings.registerOnSharedPreferenceChangeListener(this)
            refresh()
        }

        override fun onViewDetachedFromWindow(v: View) {
            markers.unregisterOnSharedPreferenceChangeListener(this)
            settings.unregisterOnSharedPreferenceChangeListener(this)
        }

        override fun onSharedPreferenceChanged(prefs: SharedPreferences, changed: String?) {
            if (changed == null || changed == key || changed == "$key.time" || changed == "$key.length" ||
                changed == SLEEP_FRIENDLY || changed == PLAYBACK_HISTORY || changed == KEY_INCOGNITO) refresh()
        }
    }
}
