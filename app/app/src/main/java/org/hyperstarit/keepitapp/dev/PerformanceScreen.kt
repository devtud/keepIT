package org.hyperstarit.keepitapp.dev

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.launch
import org.hyperstarit.keepitapp.AppContainer
import org.hyperstarit.keepitapp.ui.settings.SettingsDivider
import org.hyperstarit.keepitapp.ui.settings.SettingsGroup
import org.hyperstarit.keepitapp.ui.settings.SettingsPage
import org.hyperstarit.keepitapp.ui.settings.SettingsRow
import org.hyperstarit.keepitapp.ui.settings.rememberAppVersion
import org.hyperstarit.keepitapp.ui.theme.KeepItColors

/**
 * What [Perf] measured, in test builds only: the round to do, the numbers, and ways to send them on
 * or start again.
 */
@Composable
fun PerformanceScreen(container: AppContainer, onBack: () -> Unit) {
    PerfScreen("Settings")
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val standalone by container.appMode.standalone.collectAsState()
    val version = rememberAppVersion()
    // Read when the page opens and after "Start again", not all the time: reading draws frames too.
    var round by remember { mutableIntStateOf(0) }
    var making by remember { mutableStateOf<Int?>(null) }
    val report = remember(round) { Perf.log.report(header(context, container, version)) }

    SettingsPage(title = "Performance", onBack = onBack) {
        SettingsGroup(label = "The round to do") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(16.dp)) {
                ROUND.forEachIndexed { at, step ->
                    Text("${at + 1}. $step", color = KeepItColors.TextMuted, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        }

        SettingsGroup {
            val percent = making
            SettingsRow(
                icon = Icons.Outlined.Info,
                title = if (percent == null) "Add the test notes" else "Adding the test notes… $percent%",
                summary = if (standalone) {
                    "150 notes, and a very long text and checklist. Once is enough."
                } else {
                    "Only without a server, so that they never mix with your own: sign out of this test app first."
                },
                onClick = if (!standalone || percent != null) null else {
                    {
                        making = 0
                        scope.launch {
                            TestNotes.create(context, container.notesRepo) { making = it }
                            making = null
                            Perf.log.clear()
                            round++
                        }
                    }
                },
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Outlined.Info,
                title = "Start the numbers again",
                summary = "Before each round",
                onClick = {
                    Perf.log.clear()
                    round++
                },
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Outlined.Info,
                title = "Copy the numbers",
                onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("keepIT performance", report))
                },
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Outlined.Info,
                title = "Share the numbers",
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                    context.startActivity(Intent.createChooser(send, null))
                },
            )
        }

        SettingsGroup(label = "Measured") {
            SelectionContainer {
                Text(
                    report,
                    color = KeepItColors.Text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    softWrap = false,
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(16.dp),
                )
            }
        }
    }
}

private val ROUND = listOf(
    "Tap \"Start the numbers again\", then go back to the notes.",
    "Scroll the notes from top to bottom and back, slowly and then fast, for half a minute.",
    "Open \"Test: long text\", scroll through it, then type a few lines somewhere in the middle.",
    "Open \"Test: long checklist\", type a few new items, drag some up and down, and tick some.",
    "Open and close five other notes, some with a photo.",
    "With the notes in custom order, drag a few of them around.",
    "Come back here and copy or share the numbers.",
)

/** What the numbers depend on. Counts and sizes of the notes only, nothing of what is in them. */
private fun header(context: Context, container: AppContainer, version: String): List<String> {
    val notes = container.notesRepo.allNotes.value
    val display = context.display
    val now = display?.refreshRate ?: 0f
    val fastest = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: now
    return listOf(
        "keepIT dev $version, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
        String.format(Locale.ROOT, "Display %.0f Hz, up to %.0f", now, fastest),
        "${notes.size} notes, longest text ${notes.maxOfOrNull { it.body?.length ?: 0 } ?: 0} characters, " +
            "longest checklist ${notes.maxOfOrNull { it.checklistItems.size } ?: 0} items",
        "Running for ${Perf.uptimeMs() / 60_000} minutes",
    )
}
