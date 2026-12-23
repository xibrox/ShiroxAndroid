package dev.shirox.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp

/** App settings, kept in SharedPreferences under the same keys the Apple app uses. */
object Settings {
    private const val AUTO_NEXT = "autoNextEpisode"
    private const val TITLE_PRIORITY = "titleLanguagePriority"
    private const val READING_MODE = "mangaReadingMode"
    val titleLanguages = listOf("english", "romaji", "native")
    private lateinit var prefs: SharedPreferences
    // Compose state, so screens update as soon as a setting changes.
    private val autoNext = mutableStateOf(true)
    private val priority = mutableStateOf(titleLanguages)
    private val reading = mutableStateOf(ReadingMode.vertical)

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        autoNext.value = prefs.getBoolean(AUTO_NEXT, true)
        priority.value = prefs.getString(TITLE_PRIORITY, null)?.split(",")?.filter { it in titleLanguages } ?: titleLanguages
        reading.value = ReadingMode.entries.firstOrNull { it.name == prefs.getString(READING_MODE, null) } ?: ReadingMode.vertical
    }

    /** How manga opens, chosen in the reader. */
    var readingMode: ReadingMode
        get() = reading.value
        set(value) {
            reading.value = value
            prefs.edit().putString(READING_MODE, value.name).apply()
        }

    var autoNextEpisode: Boolean
        get() = autoNext.value
        set(value) {
            autoNext.value = value
            prefs.edit().putBoolean(AUTO_NEXT, value).apply()
        }

    /** Which AniList title to show, in order of preference. */
    val titlePriority: List<String> get() = priority.value

    fun showTitleFirst(language: String) {
        priority.value = listOf(language) + (titleLanguages - language)
        prefs.edit().putString(TITLE_PRIORITY, priority.value.joinToString(",")).apply()
    }
}

@Composable
fun SettingsScreen(open: (Screen) -> Unit) {
    Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = if (isTv()) 48.dp else 24.dp)) {
        TopBar(stringResource(R.string.settings_title), back = false)
        Column(Modifier.widthIn(max = 800.dp).edges(), Arrangement.spacedBy(12.dp)) {
            Tile(
                stringResource(R.string.modules_title), { open(Screen.ModuleList) }, Modifier.remembersFocus("modules", first = true),
                trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = faint()) },
            )
            val autoNext = Settings.autoNextEpisode
            Tile(
                stringResource(R.string.settings_auto_next_episode), { Settings.autoNextEpisode = !autoNext },
                Modifier.semantics {
                    role = Role.Switch
                    toggleableState = ToggleableState(autoNext)
                },
                note = stringResource(R.string.settings_auto_next_episode_note),
                // The row toggles it, so the switch itself takes no focus or clicks.
                trailing = { Switch(checked = autoNext, onCheckedChange = null) },
            )
            Group(stringResource(R.string.settings_title_language)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val names = mapOf(
                        "english" to R.string.settings_title_english,
                        "romaji" to R.string.settings_title_romaji,
                        "native" to R.string.settings_title_native,
                    )
                    Settings.titleLanguages.forEach { language ->
                        FilterChip(
                            selected = Settings.titlePriority.first() == language,
                            onClick = { Settings.showTitleFirst(language) },
                            label = { Text(stringResource(names.getValue(language))) },
                            modifier = Modifier,
                        )
                    }
                }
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
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().clip(tileShape).background(MaterialTheme.colorScheme.surfaceContainer).animateContentSize().padding(16.dp), Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(text, style = MaterialTheme.typography.bodySmall, color = color)
