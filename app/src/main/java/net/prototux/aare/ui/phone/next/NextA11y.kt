package net.prototux.aare.ui.phone.next

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.launch.AppLauncher
import net.prototux.aare.mirror.A11yRoot

/**
 * Whether MyPlay's accessibility service is on. The trailing "/" keeps another package that only
 * starts with ours (a .debug build) out.
 */
internal fun a11yServiceOn(ctx: Context): Boolean =
    AndroidSettings.Secure.getString(ctx.contentResolver, AndroidSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        .contains("${ctx.packageName}/")

/**
 * KF-2: a card asking for MyPlay's accessibility service, shown only while it is off. It says what
 * "Turn on with root" does before the button (shown only with su on the phone), and the button runs
 * only on the owner's tap, never on its own. If root can't do it, it says why and opens Android's
 * Accessibility settings. [onOn] tells the page to look again. [suPresent] and [enable] are for tests.
 */
@Composable
fun NextA11yTurnOnCard(
    label: String, help: String, onOn: () -> Unit, modifier: Modifier = Modifier,
    suPresent: () -> Boolean = { AppLauncher.suInstalled() },
    enable: (Context) -> A11yRoot.Outcome = { A11yRoot.enable(it) },
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val su = remember { runCatching(suPresent).getOrDefault(false) }
    // Not saveable: a recreated page has lost the tap's coroutine, so the button must come back usable.
    var busy by remember { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf<String?>(null) }
    val openSettings = { ctx.startSafely(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
    NextCard(modifier.testTag("a11y-turn-on"), highlight = true) {
        NextRow(label, icon = Icons.Outlined.TouchApp, note = RowNote.Help(help))
        if (su) Text(stringResource(R.string.next_a11y_root_info), style = NextType.Help, color = NextColors.Text2,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
        failed?.let {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                NextNote(stringResource(R.string.next_a11y_root_failed_help, it), Icons.Outlined.TouchApp)
            }
        }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (su) NextButton(
                stringResource(if (busy) R.string.next_a11y_root_busy_label else R.string.next_a11y_root_label),
                {
                    busy = true; failed = null
                    val app = ctx.applicationContext
                    scope.launch {
                        // Blocking: su can wait for the owner's grant.
                        val outcome = withContext(Dispatchers.IO) { runCatching { enable(app) }.getOrElse { e -> A11yRoot.Outcome.Failed(e.message ?: "error") } }
                        busy = false
                        when (outcome) {
                            A11yRoot.Outcome.On -> onOn()
                            is A11yRoot.Outcome.Failed -> { failed = outcome.why; openSettings() }
                        }
                    }
                },
                Modifier.weight(1f), small = true, enabled = !busy,
            )
            NextButton(stringResource(R.string.next_att_a11y_settings_label), { openSettings() },
                if (su) Modifier.weight(1f) else Modifier, if (su) ButtonKind.GHOST else ButtonKind.PRIMARY, small = true)
        }
    }
}
