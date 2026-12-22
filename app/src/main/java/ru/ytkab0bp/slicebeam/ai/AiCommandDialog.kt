package ru.ytkab0bp.slicebeam.ai

import android.app.Activity
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.fragment.BedFragment
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.ByteArrayOutputStream

private class CadiMessage(val fromUser: Boolean, val text: String, val picture: Bitmap? = null)

/** The conversation survives closing Cadi's window; it ends with the app or "Neues Gespräch". */
private object CadiMemory {
    val messages = mutableStateListOf<CadiMessage>()
    /** Request and complete answer (including commands) of each round. */
    val history = ArrayList<Pair<String, String>>()
    /** What happened since the last answer, told to the model with the next request. */
    val events = StringBuilder()

    fun remember(user: String, answer: String) {
        history += user to answer
        while (history.size > 40) history.removeAt(0)
    }

    fun clear() { messages.clear(); history.clear(); events.setLength(0) }
}

// Whole-sentence matches only: "ja, aber 6 mm" and "am Ende der Platte" are requests, not answers.
private const val FILL = """(?:[\s,.!]*(?:bitte|cadi|so|das|es|mal|gerne?|danke|passt|genau|super|perfekt|prima|machen|mach|los|jetzt))*[\s,.!]*$"""
private val YES = Regex("""^\s*(?:ja+|jo+|jep|jawohl|ok|okay|mach|mach das|mach es|ausf[üu]hren|los|leg los|genau|klar|passt|perfekt|super|bitte|gerne|einverstanden)""" + FILL, RegexOption.IGNORE_CASE)
private val NO = Regex("""^\s*(?:nein|ne|nee|n[öo]|stop|stopp|abbrechen|lass|lass es|lass das|lieber nicht|warte|doch nicht)""" + FILL, RegexOption.IGNORE_CASE)
private val BYE = Regex("""^\s*(?:(?:ok|okay|danke|super)[\s,]*)?(?:tsch[üu]ss|danke,? das w[aä]rs?|das wars|das war'?s|das war es|bis sp[äa]ter|bis dann|ciao|cadi beenden|gespr[äa]ch beenden)""" + FILL, RegexOption.IGNORE_CASE)

private fun picture(m: BuiltModel) = Bitmap.createBitmap(m.picture, m.pictureSize, m.pictureSize, Bitmap.Config.ARGB_8888)

private fun jpeg(scene: AiCommandExecutor.Scene): ByteArray? = scene.picture?.let { px ->
    val bitmap = Bitmap.createBitmap(px, scene.pictureSize, scene.pictureSize, Bitmap.Config.ARGB_8888)
    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray().also { bitmap.recycle() }
}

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
    val messages = CadiMemory.messages
    var input by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<List<AiCommand>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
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
        busy = true
        status = "Moment, ich mach das …"
        AiCommandExecutor.execute(bed, commands) { report ->
            busy = false
            val what = commands.filter { it !is AiCommand.Say }.joinToString("; ") { it.describe() }
            CadiMemory.events.append("[Ausgeführt: ").append(what)
            if (report.failures.isNotEmpty()) CadiMemory.events.append(". Fehlgeschlagen: ").append(report.failures.joinToString("; "))
            report.size?.let { CadiMemory.events.append(". Größe jetzt ").append(it) }
            CadiMemory.events.append("]\n")
            if (closed) return@execute
            if (report.failures.isEmpty() && commands.all { it is AiCommand.Open }) { cadiSays("Ist offen.", false); close(); return@execute }
            val text = buildString {
                if (report.failures.isEmpty()) append(when {
                    commands.any { it is AiCommand.Undo } && report.done == 1 -> "Alles klar, ist zurückgenommen."
                    commands.any { it is AiCommand.Build || (it is AiCommand.Script && !it.edit) } -> "Da steht es! Dreh es ruhig mal und schau, ob es dir so gefällt."
                    commands.any { it.isColor } && report.done == 1 -> "Fertig, die Farbe sitzt."
                    report.size != null -> "Fertig! Das Teil misst jetzt ${report.size}."
                    else -> "Erledigt."
                }) else {
                    if (report.done > 0) append("Den Rest habe ich gemacht, aber hier hakt es: ") else append("Das hat leider nicht geklappt: ")
                    append(report.failures.joinToString("; ")).append('.')
                }
                for (n in report.notes) append(' ').append(n)
            }
            cadiSays(text, true)
        }
    }

    fun answer(userText: String, commands: List<AiCommand>, raw: String? = null, sources: List<String> = emptyList()) {
        val says = commands.filterIsInstance<AiCommand.Say>().joinToString(" ") { it.text }
        val actions = commands.filter { it !is AiCommand.Say }
        val opensOnly = actions.isNotEmpty() && actions.all { it is AiCommand.Open }
        val edits = actions.filter { !it.createsObject && !it.isAppAction }
        if (edits.isNotEmpty() && actions.none { it.createsObject } && AiCommandExecutor.objectCount(bed) == 0) {
            val r = "Das Druckbett ist noch leer, da kann ich nichts ändern. Soll ich dir etwas Neues bauen? Sag zum Beispiel „Würfel 50 mm“."
            CadiMemory.remember(userText, "SAY $r")
            cadiSays(r, true)
            return
        }
        // Without the model's own check, tell right away when a colour is not loaded.
        if (raw == null && actions.none { it is AiCommand.SetSlot }) actions.firstNotNullOfOrNull { AiAppActions.colorProblem(it) }?.let {
            CadiMemory.remember(userText, "SAY $it")
            cadiSays(it, true)
            return
        }
        CadiMemory.remember(userText, raw ?: (listOf("SAY " + says.ifBlank { "Okay." }) + actions.map { "[" + it.describe() + "]" }).joinToString("\n"))
        val reply = when {
            actions.isEmpty() -> says.ifBlank { "Hm, da bin ich gerade nicht mitgekommen. Sagst du es nochmal anders?" }
            opensOnly -> says.ifBlank { "Klar, mach ich auf." }
            else -> says.ifBlank { "Hab ich so verstanden – passt das?" }
        } + (if (sources.isEmpty()) "" else "\nQuellen: " + sources.joinToString(", "))
        if (opensOnly) { messages += CadiMessage(false, reply); execute(actions); return }
        for (b in actions) b.model?.let { messages += CadiMessage(false, b.describe(), picture(it)) }
        pending = actions
        cadiSays(reply, true)
    }

    fun submit(text: String) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        messages += CadiMessage(true, t)
        input = ""
        offerDownload = false
        var correcting = false
        if (pending.isNotEmpty()) {
            when {
                YES.matches(t) -> { execute(pending); return }
                NO.matches(t) -> { pending = emptyList(); CadiMemory.events.append("[Vorschlag abgelehnt]\n"); cadiSays("Alles klar, dann lassen wir es.", true); return }
            }
            // A correction: the proposal was not carried out and is replaced by the next answer.
            CadiMemory.events.append("[Der letzte Vorschlag wurde NICHT ausgeführt, der Nutzer möchte ihn ändern oder ergänzen]\n")
            pending = emptyList()
            correcting = true
        }
        if (BYE.matches(t)) { cadiSays("Bis später, viel Spaß beim Drucken!", false); ViewUtils.postOnMainThread({ close() }, 1800); return }
        val layers = AiAppActions.layerInfo()
        val quick = AiCommandParser.parse(t, layers)
        val ready = AiBrain.isReady(context)
        if (quick.isNotEmpty() && (!ready || (AiCommandParser.isClear(t) && !correcting))) {
            val unsure = !AiCommandParser.isClear(t) && quick.none { it is AiCommand.Say }
            val before = CadiMemory.events.toString()
            CadiMemory.events.setLength(0)
            answer(before + t, if (unsure) listOf<AiCommand>(AiCommand.Say("Ohne Sprachmodell verstehe ich nur einfache Sätze. Schau bitte genau, ob das stimmt:")) + quick else quick)
            return
        }
        if (!ready) {
            val offline = AiKnowledge.offlineAnswer(t)
            if (offline != null) { CadiMemory.remember(t, "SAY $offline"); cadiSays(offline, true); return }
            offerDownload = true
            cadiSays("Dafür brauche ich mein Sprachmodell. Am schlauesten bin ich mit einem Gemini-Schlüssel (Reiter „Einstellungen“), ohne Internet geht auch ein Modell aus dem Reiter „Modell“.", false)
            return
        }
        busy = true
        status = "Cadi denkt nach …"
        val live = CadiMessage(false, "…")
        messages += live
        var shown = live
        fun show(text: String?) {
            val i = messages.indexOf(shown)
            if (i < 0) return
            if (text == null) messages.removeAt(i) else { shown = CadiMessage(false, text); messages[i] = shown }
        }
        val events = CadiMemory.events.toString()
        val past = CadiMemory.history.toList()
        CadiBlender.begin()
        Thread {
            val result = runCatching {
                val scene = AiCommandExecutor.scene(bed, AiBrain.usesOnline() && AiSettings.sendPicture)
                AiBrain.interpret(
                    context, t, past, scene.text + (if (events.isEmpty()) "" else "\n$events"), layers, jpeg(scene),
                    check = { commands, tell -> AiCommandExecutor.check(bed, commands, tell) },
                    onStatus = { s -> ViewUtils.postOnMainThread { status = s } },
                    onPartial = { partial -> if (partial.isNotBlank()) ViewUtils.postOnMainThread { if (busy) show(partial) } },
                )
            }
            CadiBlender.finish(context.applicationContext, result.isSuccess)
            ViewUtils.postOnMainThread {
                busy = false
                show(null)
                if (closed) return@postOnMainThread
                result.onSuccess { CadiMemory.events.setLength(0); answer(events + t, it.commands, it.raw, it.sources) }
                    .onFailure { cadiSays(it.message ?: "Da ist etwas schiefgelaufen (${it.javaClass.simpleName}). Versuch es bitte nochmal.", true) }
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
            else cadiSays("Hey, schön dich zu sehen! Woran arbeiten wir?", true)
        } else if (!initialRequest.isNullOrBlank()) submit(initialRequest)
        AiBrain.warmUp(context)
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
                    FilterChip(selected = false, enabled = !busy, onClick = { pending = emptyList(); CadiMemory.clear(); cadiSays("Neues Blatt! Was machen wir?", false) }, label = { Text("Neu") })
                }
                val scroll = rememberScrollState()
                LaunchedEffect(messages.size, pending.size) { scroll.animateScrollTo(scroll.maxValue) }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (m in messages) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
                            Column(
                                Modifier
                                    .background(
                                        if (m.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                m.picture?.let { Image(it.asImageBitmap(), contentDescription = m.text, modifier = Modifier.size(220.dp)) }
                                Text(m.text)
                            }
                        }
                    }
                    if (pending.isNotEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(12.dp)).padding(10.dp),
                        ) {
                            Text("Vorschau:", style = MaterialTheme.typography.labelLarge)
                            for (c in pending) Text("• " + if (c.isColor && pending.any { it is AiCommand.SetSlot }) c.describe() else AiAppActions.describe(c))
                        }
                    }
                    if (busy) Text(status, style = MaterialTheme.typography.bodySmall)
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
                        TextButton(onClick = { messages += CadiMessage(true, "Nein"); pending = emptyList(); CadiMemory.events.append("[Vorschlag abgelehnt]\n"); cadiSays("Alles klar, dann lassen wir es.", true) }) { Text("Nein") }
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
