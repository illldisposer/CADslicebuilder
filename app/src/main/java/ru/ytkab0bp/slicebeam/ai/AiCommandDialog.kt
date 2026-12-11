package ru.ytkab0bp.slicebeam.ai

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.utils.ViewUtils

private data class CadiMessage(val fromUser: Boolean, val text: String)

private val YES = Regex("""^\s*(?:ja|jo|jep|jawohl|ok|okay|mach|mach das|mach es|ausf[üu]hren|los|genau|klar|passt|bitte|gerne)\b""", RegexOption.IGNORE_CASE)
private val NO = Regex("""^\s*(?:nein|ne|nee|stop|stopp|abbrechen|lass|lieber nicht|warte)\b""", RegexOption.IGNORE_CASE)
private val BYE = Regex("""\b(?:tsch[üu]ss|danke das wars|das wars|ende|beenden|schluss)\b""", RegexOption.IGNORE_CASE)

/** Cadi: chat window with text and voice, preview, confirmation and hands-free conversation. */
@Composable
internal fun AiCommandDialog(
    bed: BedFragment,
    initialRequest: String?,
    startHandsFree: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val messages = remember { mutableStateListOf<CadiMessage>() }
    val history = remember { ArrayList<Pair<String, String>>() }
    var input by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<List<AiCommand>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var offerDownload by remember { mutableStateOf(false) }
    var handsFree by remember { mutableStateOf(startHandsFree || AiVoice.pref(AiVoice.PREF_HANDS_FREE)) }
    var wake by remember { mutableStateOf(AiVoice.pref(AiVoice.PREF_WAKE)) }
    var listening by remember { mutableStateOf(false) }
    var closed by remember { mutableStateOf(false) }

    fun cadiSays(text: String, thenListen: Boolean) {
        messages += CadiMessage(false, text)
        if (handsFree && !closed) {
            AiVoice.speak(context, text) { if (thenListen && handsFree && !closed) listenNow() }
        }
    }

    fun close() {
        closed = true
        AiVoice.stopListening()
        AiVoice.stopSpeaking()
        onDismiss()
    }

    fun execute(commands: List<AiCommand>) {
        pending = emptyList()
        val errors = AiCommandExecutor.execute(bed, commands)
        val opened = commands.any { it is AiCommand.Open }
        if (errors.isNotEmpty()) cadiSays("Das ging nicht: " + errors.joinToString("; "), true)
        else if (opened) { cadiSays("Ist offen.", false); close() }
        else cadiSays("Erledigt. Rückgängig geht mit dem Rückgängig-Knopf.", true)
    }

    fun answer(userText: String, commands: List<AiCommand>) {
        val says = commands.filterIsInstance<AiCommand.Say>().joinToString(" ") { it.text }
        val actions = commands.filter { it !is AiCommand.Say }
        val opensOnly = actions.isNotEmpty() && actions.all { it is AiCommand.Open }
        val reply = when {
            actions.isEmpty() -> says.ifBlank { "Hmm, das habe ich nicht verstanden." }
            opensOnly -> says.ifBlank { "Mach ich." }
            else -> (if (says.isNotBlank()) "$says " else "") + "Soll ich das so machen?"
        }
        val edits = actions.filter { !it.createsObject && !it.isAppAction }
        if (edits.isNotEmpty() && actions.none { it.createsObject } && AiCommandExecutor.objectCount(bed) == 0) {
            val r = "Auf dem Druckbett liegt noch nichts, das ich ändern kann. Soll ich dir stattdessen einen neuen Körper bauen? Sag z. B. „Würfel 150 mm“ oder „Zylinder 40 mal 20“."
            history += userText to r
            cadiSays(r, true)
            return
        }
        history += userText to reply
        if (opensOnly) { messages += CadiMessage(false, reply); execute(actions); return }
        pending = actions
        cadiSays(reply, true)
    }

    fun submit(text: String) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        messages += CadiMessage(true, t)
        input = ""
        offerDownload = false
        if (pending.isNotEmpty()) {
            when {
                YES.containsMatchIn(t) -> { execute(pending); return }
                NO.containsMatchIn(t) -> { pending = emptyList(); cadiSays("Okay, lasse ich.", true); return }
            }
            pending = emptyList()
        }
        if (BYE.containsMatchIn(t)) { cadiSays("Bis später!", false); ViewUtils.postOnMainThread({ close() }, 1500); return }
        val quick = AiCommandParser.parse(t)
        if (quick.isNotEmpty()) { answer(t, quick); return }
        if (!AiBrain.isReady(context)) {
            val offline = AiKnowledge.offlineAnswer(t)
            if (offline != null) { history += t to offline; cadiSays(offline, true); return }
            offerDownload = true
            cadiSays("Dafür brauche ich ein Sprachmodell. Wähle eins im Reiter „Modell“ oder trag einen Gemini-Schlüssel ein.", false)
            return
        }
        busy = true
        val live = messages.size
        messages += CadiMessage(false, "…")
        Thread {
            val result = runCatching {
                AiBrain.interpret(context, t, history.toList(), AiCommandExecutor.sceneInfo(bed)) { partial ->
                    if (partial.isNotBlank()) ViewUtils.postOnMainThread {
                        if (!closed && live < messages.size) messages[live] = CadiMessage(false, partial)
                    }
                }
            }
            ViewUtils.postOnMainThread {
                busy = false
                if (closed) return@postOnMainThread
                if (live < messages.size) messages.removeAt(live)
                result.onSuccess { answer(t, it) }
                    .onFailure { cadiSays("Fehler in der KI: " + (it.message ?: it.javaClass.simpleName), true) }
            }
        }.start()
    }

    fun listenNowImpl() {
        if (closed) return
        val act = activity ?: return
        if (!AiVoice.hasMic(act)) { AiVoice.requestMic(act); cadiSays("Bitte erlaube mir das Mikrofon und tippe dann nochmal aufs Mikro.", false); return }
        listening = true
        AiVoice.listen(act, onPartial = { input = it }) { text ->
            listening = false
            if (closed) return@listen
            if (text.isNullOrBlank()) {
                if (handsFree) ViewUtils.postOnMainThread({ if (handsFree && !closed && !busy) listenNowImpl() }, 400)
                return@listen
            }
            submit(AiVoice.afterWakeWord(text) ?: text)
        }
    }
    listenNowRef = ::listenNowImpl

    LaunchedEffect(Unit) {
        CadiLauncher.dialogOpen(true)
        if (messages.isEmpty()) {
            if (!initialRequest.isNullOrBlank()) submit(initialRequest)
            else cadiSays("Hey, ich bin Cadi. Was soll ich machen?", true)
        }
    }
    DisposableEffect(Unit) { onDispose { CadiLauncher.dialogOpen(false); AiVoice.stopListening(); AiBrain.stop() } }
    var engineLabel by remember { mutableStateOf(AiBrain.engineLabel(context)) }

    AlertDialog(
        onDismissRequest = { close() },
        title = {
            Column {
                Text("Cadi")
                Text(engineLabel, style = MaterialTheme.typography.bodySmall)
            }
        },
        text = {
          Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                listOf("Chat", "Modell", "Stimme", "Einstellungen").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i; engineLabel = AiBrain.engineLabel(context) }, text = { Text(label) })
                }
            }
            when (tab) {
            1 -> CadiModelsTab { engineLabel = AiBrain.engineLabel(context); offerDownload = false }
            2 -> CadiVoiceTab()
            3 -> CadiSettingsTab {
                engineLabel = AiBrain.engineLabel(context)
                handsFree = AiVoice.pref(AiVoice.PREF_HANDS_FREE)
                wake = AiVoice.pref(AiVoice.PREF_WAKE)
            }
            else ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = handsFree, onClick = {
                        handsFree = !handsFree
                        AiVoice.setPref(AiVoice.PREF_HANDS_FREE, handsFree)
                        if (handsFree) listenNowImpl() else { AiVoice.stopListening(); AiVoice.stopSpeaking(); listening = false }
                    }, label = { Text("Freihand") })
                    FilterChip(selected = wake, onClick = {
                        wake = !wake
                        AiVoice.setPref(AiVoice.PREF_WAKE, wake)
                        activity?.let { if (wake && !AiVoice.hasMic(it)) AiVoice.requestMic(it) }
                        CadiLauncher.refresh()
                    }, label = { Text("„Hey Cadi“") })
                }
                val scroll = rememberScrollState()
                LaunchedEffect(messages.size, pending.size) { scroll.animateScrollTo(scroll.maxValue) }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (m in messages) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
                            Text(
                                m.text,
                                modifier = Modifier
                                    .background(
                                        if (m.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                    if (pending.isNotEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(12.dp)).padding(10.dp),
                        ) {
                            Text("Vorschau:", style = MaterialTheme.typography.labelLarge)
                            for (c in pending) Text("• " + AiAppActions.describe(c))
                        }
                    }
                    if (busy) Text("Cadi denkt nach …", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text(if (listening) "Ich höre zu …" else "Schreib oder sprich mit Cadi") },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { if (listening) { AiVoice.stopListening(); listening = false } else listenNowImpl() }, enabled = !busy) {
                        Text(if (listening) "■" else "🎤")
                    }
                }
            }
            }
          }
        },
        confirmButton = {
            Row {
                when {
                    pending.isNotEmpty() -> {
                        TextButton(onClick = { messages += CadiMessage(true, "Nein"); pending = emptyList(); cadiSays("Okay, lasse ich.", true) }) { Text("Nein") }
                        TextButton(onClick = { messages += CadiMessage(true, "Ja"); execute(pending) }) { Text("Ausführen") }
                    }
                    busy -> TextButton(onClick = { AiBrain.stop() }) { Text("Stopp") }
                    offerDownload && tab == 0 -> TextButton(onClick = { tab = 1 }) { Text("Modell wählen") }
                    tab != 0 -> TextButton(onClick = { tab = 0 }) { Text("Zum Chat") }
                    else -> TextButton(onClick = { submit(input) }, enabled = !busy && input.isNotBlank()) { Text("Senden") }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { close() }) { Text("Schließen") }
        },
    )
}

/** Late-bound so cadiSays() can start listening before listenNowImpl is declared. */
private var listenNowRef: (() -> Unit)? = null
private fun listenNow() { listenNowRef?.invoke() }
