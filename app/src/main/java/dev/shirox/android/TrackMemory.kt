package dev.shirox.android

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONException
import org.json.JSONObject

/**
 * What was picked for a show, so its next episode starts the same way. Tracks go by name: their numbers
 * mean nothing from one file to the next.
 */
data class TrackChoice(val audio: String? = null, val subtitle: String? = null, val delayMs: Long = 0) {
    companion object {
        /** In place of a name when subtitles were turned off. */
        const val OFF = ""

        fun parse(json: String): TrackChoice? = try {
            JSONObject(json).run { TrackChoice(opt("audio") as? String, opt("subtitle") as? String, optLong("delay")) }
        } catch (_: JSONException) {
            null
        }
    }

    fun toJson(): String = JSONObject().put("audio", audio).put("subtitle", subtitle).put("delay", delayMs).toString()
}

object TrackMemory {
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tracks", Context.MODE_PRIVATE)
    }

    fun of(show: String) = prefs.getString(show, null)?.let(TrackChoice::parse) ?: TrackChoice()

    fun change(show: String, how: (TrackChoice) -> TrackChoice) = prefs.edit().putString(show, how(of(show)).toJson()).apply()
}
