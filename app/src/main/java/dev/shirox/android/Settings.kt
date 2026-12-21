package dev.shirox.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
    Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium)

        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp)
                .focusRing(RoundedCornerShape(12.dp))
                .toggleable(Settings.autoNextEpisode, role = Role.Switch) { Settings.autoNextEpisode = it }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_auto_next_episode), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.settings_auto_next_episode_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // The row toggles it, so the switch itself takes no focus or clicks.
            Switch(checked = Settings.autoNextEpisode, onCheckedChange = null)
        }

        Text(stringResource(R.string.settings_title_language), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp, top = 24.dp))
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    modifier = Modifier.focusRing(),
                )
            }
        }
        Text(stringResource(R.string.settings_title_language_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))

        Text(stringResource(R.string.settings_anilist), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp, top = 24.dp))
        val account = Account.current
        Text(
            when {
                account == null -> stringResource(R.string.settings_anilist_note)
                account.refused -> stringResource(R.string.anilist_refused)
                else -> stringResource(R.string.settings_anilist_signed_in, account.name)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (account?.refused == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (account == null || account.refused) {
                FilledTonalButton(onClick = { open(Screen.AniListLogin) }, modifier = Modifier.focusRing()) {
                    Text(stringResource(if (account == null) R.string.settings_anilist_sign_in else R.string.settings_anilist_sign_in_again))
                }
            }
            if (account != null) {
                OutlinedButton(onClick = { Account.signOut() }, modifier = Modifier.focusRing()) { Text(stringResource(R.string.settings_anilist_sign_out)) }
            }
        }

        FilledTonalButton(onClick = { open(Screen.ModuleList) }, modifier = Modifier.padding(top = 24.dp).focusRing()) {
            Text(stringResource(R.string.modules_title))
        }
    }
}
