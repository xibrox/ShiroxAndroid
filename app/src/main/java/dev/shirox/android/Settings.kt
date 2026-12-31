package dev.shirox.android

import android.content.Context
import android.content.SharedPreferences
import android.text.format.Formatter
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** App settings, kept in SharedPreferences under the same keys the Apple app uses. */
object Settings {
    private lateinit var prefs: SharedPreferences
    private val all = mutableListOf<Setting<*>>()

    /** Compose state, so screens update as soon as a setting changes. */
    private class Setting<T>(val default: T, val read: (SharedPreferences) -> T?, val write: SharedPreferences.Editor.(T) -> Unit) : ReadWriteProperty<Settings, T> {
        private val now = mutableStateOf(default)

        init {
            all += this
        }

        fun load() {
            now.value = read(prefs) ?: default
        }

        override fun getValue(thisRef: Settings, property: KProperty<*>) = now.value
        override fun setValue(thisRef: Settings, property: KProperty<*>, value: T) {
            now.value = value
            prefs.edit().apply { write(value) }.apply()
        }
    }

    private fun flag(key: String, default: Boolean) = Setting(default, { it.getBoolean(key, default) }, { putBoolean(key, it) })
    private fun number(key: String, default: Int) = Setting(default, { it.getInt(key, default) }, { putInt(key, it) })
    private fun text(key: String, default: String) = Setting(default, { it.getString(key, default) }, { putString(key, it) })
    private inline fun <reified T : Enum<T>> choice(key: String, default: T) =
        Setting(default, { prefs -> enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } }, { putString(key, it.name) })

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        all.forEach { it.load() }
    }

    /** The module a kind was last looked for on, which comes first the next time. */
    fun lastModule(kind: ModuleKind): String? = prefs.getString("lastModule.$kind", null)
    fun usedModule(kind: ModuleKind, id: String) = prefs.edit().putString("lastModule.$kind", id).apply()

    /** How manga opens, chosen in the reader. */
    var readingMode by choice("mangaReadingMode", ReadingMode.vertical)
    /** How wide a scrolling chapter is on a screen with room to spare, chosen in the reader. */
    var pageWidth by choice("mangaPageWidth", PageWidth.normal)
    /** In dp a second, for a chapter that scrolls by itself. */
    var autoScrollSpeed by number("mangaAutoScrollSpeed", 120)

    var autoNextEpisode by flag("autoNextEpisode", true)
    /** Jumps over openings, recaps, credits and previews, each once an episode. */
    var autoSkip by flag("autoSkipSegments", true)
    /** Plays an episode on the stream its show was last watched on, without asking. */
    var sameStream by flag("autoPickLastStream", false)
    /** Seconds. */
    var skipLength by number("playerSkipShort", 10)
    val skipLengths = listOf(5, 10, 15, 30)
    /** The most lines a stream plays at unless another is picked in the player; "auto" for what the connection can take. */
    var quality by text("preferredQuality", "auto")
    val qualities = listOf("auto", "1080", "720", "480")
    /** A language code, or empty for what the stream and the device say. */
    var audioLanguage by text("preferredAudioLanguage", "")
    val audioLanguages = listOf("", "ja", "en")
    /** How much of an episode counts as watching it, here and on AniList, in percent. */
    var watched by number("watchedPercentage", 90)
    val watchedChoices = listOf(75, 80, 85, 90, 95)

    var subtitleSize by choice("subtitle.size", SubtitleSize.normal)
    var subtitleColor by choice("subtitle.color", SubtitleColor.white)
    var subtitleBack by choice("subtitle.back", SubtitleBack.outline)
    var subtitlePlace by choice("subtitle.place", SubtitlePlace.normal)

    val titleLanguages = listOf("english", "romaji", "native")
    /** Which AniList title to show, in order of preference. */
    var titlePriority by Setting(
        titleLanguages,
        { prefs -> prefs.getString("titleLanguagePriority", null)?.split(",")?.filter { it in titleLanguages }?.ifEmpty { null } },
        { putString("titleLanguagePriority", it.joinToString(",")) },
    )
        private set

    fun showTitleFirst(language: String) {
        titlePriority = listOf(language) + (titleLanguages - language)
    }
}

@Composable
fun SettingsScreen(open: (Screen) -> Unit) {
    Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = if (isTv()) 48.dp else 24.dp)) {
        TopBar(stringResource(R.string.settings_title), back = false)
        Column(Modifier.widthIn(max = 800.dp).edges(), Arrangement.spacedBy(12.dp)) {
            Tile(
                stringResource(R.string.modules_title), { open(Screen.ModuleList()) }, Modifier.remembersFocus("modules", first = true),
                trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = faint()) },
            )
            Tile(
                stringResource(R.string.modules_paste), { open(Screen.ModuleList(paste = true)) }, Modifier.remembersFocus("paste"),
                note = stringResource(if (isTv()) R.string.modules_paste_note_tv else R.string.modules_paste_note),
                trailing = { Icon(Icons.Filled.Add, null, tint = faint()) },
            )

            Heading(R.string.settings_playback)
            Toggle(R.string.settings_auto_skip, R.string.settings_auto_skip_note, Settings.autoSkip) { Settings.autoSkip = it }
            Toggle(R.string.settings_auto_next_episode, R.string.settings_auto_next_episode_note, Settings.autoNextEpisode) { Settings.autoNextEpisode = it }
            Toggle(R.string.settings_same_stream, R.string.settings_same_stream_note, Settings.sameStream) { Settings.sameStream = it }
            Group(stringResource(R.string.settings_quality)) {
                Chips(Settings.qualities, Settings.quality, { if (it == "auto") stringResource(R.string.player_automatic) else stringResource(R.string.player_height, it.toInt()) }) { Settings.quality = it }
                Note(stringResource(R.string.settings_quality_note))
            }
            Group(stringResource(R.string.settings_audio_language)) {
                Chips(Settings.audioLanguages, Settings.audioLanguage, { stringResource(when (it) { "ja" -> R.string.settings_audio_japanese; "en" -> R.string.settings_title_english; else -> R.string.player_automatic }) }) { Settings.audioLanguage = it }
                Note(stringResource(R.string.settings_audio_language_note))
            }
            Group(stringResource(R.string.settings_skip_length)) {
                Chips(Settings.skipLengths, Settings.skipLength, { stringResource(R.string.settings_seconds, it) }) { Settings.skipLength = it }
            }
            Group(stringResource(R.string.settings_watched)) {
                Chips(Settings.watchedChoices, Settings.watched, { stringResource(R.string.settings_percent, it) }) { Settings.watched = it }
                Note(stringResource(R.string.settings_watched_note))
            }

            Heading(R.string.player_subtitles)
            Column(Modifier.fillMaxWidth().clip(tileShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), Arrangement.spacedBy(12.dp)) {
                SubtitleLook()
            }

            Heading(R.string.settings_library)
            Group(stringResource(R.string.settings_title_language)) {
                Chips(Settings.titleLanguages, Settings.titlePriority.first(), {
                    stringResource(when (it) { "english" -> R.string.settings_title_english; "romaji" -> R.string.settings_title_romaji; else -> R.string.settings_title_native })
                }) { Settings.showTitleFirst(it) }
                Note(stringResource(R.string.settings_title_language_note))
            }
            Group(stringResource(R.string.settings_anilist)) {
                val account = Account.current
                Note(
                    when {
                        account == null -> stringResource(R.string.settings_anilist_note)
                        account.refused -> stringResource(R.string.anilist_refused)
                        else -> stringResource(R.string.settings_anilist_signed_in, account.name)
                    },
                    if (account?.refused == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                    if (account == null || account.refused) {
                        Button(onClick = { open(Screen.AniListLogin) }, modifier = Modifier) {
                            Text(stringResource(if (account == null) R.string.settings_anilist_sign_in else R.string.settings_anilist_sign_in_again))
                        }
                    }
                    if (account != null) {
                        OutlinedButton(onClick = { Account.signOut() }, modifier = Modifier) { Text(stringResource(R.string.settings_anilist_sign_out)) }
                    }
                }
            }

            Heading(R.string.settings_app)
            ClearCache()
            val context = LocalContext.current
            Note(stringResource(R.string.settings_version, remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }))
        }
    }
}

/** Artwork is all that is kept outside the library and the downloads, and it comes back as it is looked at. */
@Composable
private fun ClearCache() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val images = SingletonImageLoader.get(context)
    var size by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { size = withContext(Dispatchers.IO) { images.diskCache?.size } }
    Tile(
        stringResource(R.string.settings_clear_cache),
        {
            scope.launch {
                images.memoryCache?.clear()
                size = withContext(Dispatchers.IO) { images.diskCache?.run { clear(); this.size } }
            }
        },
        note = stringResource(R.string.settings_clear_cache_note, Formatter.formatShortFileSize(context, size ?: 0)),
    )
}

/** How plain subtitles look, here and in the player, where the picture shows it at once. */
@Composable
fun SubtitleLook() {
    Label(R.string.subtitles_size)
    Chips(SubtitleSize.entries, Settings.subtitleSize, { stringResource(it.label) }) { Settings.subtitleSize = it }
    Label(R.string.subtitles_color)
    Chips(SubtitleColor.entries, Settings.subtitleColor, { stringResource(it.label) }) { Settings.subtitleColor = it }
    Label(R.string.subtitles_background)
    Chips(SubtitleBack.entries, Settings.subtitleBack, { stringResource(it.label) }) { Settings.subtitleBack = it }
    Label(R.string.subtitles_position)
    Chips(SubtitlePlace.entries, Settings.subtitlePlace, { stringResource(it.label) }) { Settings.subtitlePlace = it }
    Note(stringResource(R.string.subtitles_note))
}

@Composable
fun Label(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.titleSmall)

@Composable
private fun Heading(text: Int) = Text(stringResource(text), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun <T> Chips(all: List<T>, chosen: T, name: @Composable (T) -> String, choose: (T) -> Unit) {
    val current = remember { FocusRequester() }
    // A remote comes to the one chosen, not to whichever is nearest.
    val enter = if (chosen in all) Modifier.focusProperties { enter = { current } } else Modifier
    FlowRow(enter.focusGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        all.forEach { each -> FilterChip(each == chosen, { choose(each) }, { Text(name(each)) }, if (each == chosen) Modifier.focusRequester(current) else Modifier) }
    }
}

@Composable
private fun Toggle(title: Int, note: Int, on: Boolean, set: (Boolean) -> Unit) = Tile(
    stringResource(title), { set(!on) },
    Modifier.semantics {
        role = Role.Switch
        toggleableState = ToggleableState(on)
    },
    note = stringResource(note),
    // The row toggles it, so the switch itself takes no focus or clicks.
    trailing = { Switch(checked = on, onCheckedChange = null) },
)

@Composable
private fun Group(title: String, content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().clip(tileShape).background(MaterialTheme.colorScheme.surfaceContainer).animateContentSize().padding(16.dp), Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, style = MaterialTheme.typography.bodySmall, color = color)
