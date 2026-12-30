package dev.shirox.android

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvContract.WatchNextPrograms
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import dev.shirox.core.WatchProgress

/** Continue Watching in the TV's own home screen, beside other apps' shows. */
object TvLauncher {
    /** Extra of [MainActivity]'s intent: the show to go on with. */
    const val SHOW = "show"
    private const val AT_MOST = 5

    /** Blocking. Does nothing on a phone, which has no such row. */
    fun update(context: Context) {
        if (Build.VERSION.SDK_INT < 26 || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return
        try {
            write(context)
        } catch (e: Exception) {
            // Some TVs come without the provider, or with one that refuses.
            Log.w("Shirox", "The launcher's row wasn't updated", e)
        }
    }

    @RequiresApi(26)
    private fun write(context: Context) {
        val resolver = context.contentResolver
        val cards = Core.library.continueWatching().filter { it.moduleId != null && it.detailHref != null }.take(AT_MOST).associateBy { it.showKey }.toMutableMap()
        // Only this app's own rows are given.
        val columns = arrayOf(WatchNextPrograms._ID, WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS)
        resolver.query(WatchNextPrograms.CONTENT_URI, columns, null, null, null)?.use { rows ->
            while (rows.moveToNext()) {
                val card = cards[rows.getString(1)]
                // Left alone unless watched since, so one taken off the launcher stays off.
                if (card != null && card.updatedAt * 1000 <= rows.getLong(2)) cards.remove(card.showKey)
                else resolver.delete(ContentUris.withAppendedId(WatchNextPrograms.CONTENT_URI, rows.getLong(0)), null, null)
            }
        }
        val added = cards.values.count { resolver.insert(WatchNextPrograms.CONTENT_URI, it.row(context)) != null }
        Log.d("Shirox", "The launcher's row: $added added")
    }

    @RequiresApi(26)
    private fun WatchProgress.row(context: Context) = ContentValues().apply {
        val next = totalSeconds <= 0
        put(WatchNextPrograms.COLUMN_TYPE, if (isMovie) WatchNextPrograms.TYPE_MOVIE else WatchNextPrograms.TYPE_TV_EPISODE)
        put(WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, if (next) WatchNextPrograms.WATCH_NEXT_TYPE_NEXT else WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
        put(WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, updatedAt * 1000)
        put(WatchNextPrograms.COLUMN_TITLE, mediaTitle)
        if (!isMovie) {
            put(WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, episodeNumber.toString())
            season?.let { put(WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, it.toString()) }
        }
        put(WatchNextPrograms.COLUMN_POSTER_ART_URI, imageUrl)
        put(WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, WatchNextPrograms.ASPECT_RATIO_2_3)
        if (!next) {
            put(WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, (watchedSeconds * 1000).toInt())
            put(WatchNextPrograms.COLUMN_DURATION_MILLIS, (totalSeconds * 1000).toInt())
        }
        put(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, showKey)
        put(WatchNextPrograms.COLUMN_INTENT_URI, Intent(context, MainActivity::class.java).putExtra(SHOW, showKey).toUri(Intent.URI_INTENT_SCHEME))
    }
}
