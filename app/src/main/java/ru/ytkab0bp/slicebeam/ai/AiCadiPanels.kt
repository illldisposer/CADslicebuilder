package ru.ytkab0bp.slicebeam.ai

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.ytkab0bp.slicebeam.utils.ViewUtils
import java.io.File
import java.util.Locale

private fun gb(bytes: Long) = if (bytes <= 0) "?" else String.format(Locale.GERMANY, "%.2f GB", bytes / 1e9)

/** Shared download state so a running download survives tab switches. */
internal object CadiDownloads {
    var current by mutableStateOf<AiModels.HfFile?>(null)
    var progress by mutableStateOf(0f)
    var error by mutableStateOf<String?>(null)
    @Volatile var cancel = false

    fun start(context: android.content.Context, f: AiModels.HfFile, onDone: (File) -> Unit) {
        if (current != null) return
        current = f; progress = 0f; error = null; cancel = false
        Thread {
            val r = runCatching { AiModels.download(context, f, { cancel }) { p -> ViewUtils.postOnMainThread { progress = p } } }
            ViewUtils.postOnMainThread {
                current = null
                r.onSuccess { onDone(it) }.onFailure { error = it.message ?: it.javaClass.simpleName }
            }
        }.start()
    }
}

@Composable
internal fun CadiModelsTab(onChanged: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    val local = remember(refresh) { AiModels.local(context) }
    val active = remember(refresh) { AiModels.active(context)?.absolutePath }
    var query by remember { mutableStateOf("") }
    val results = remember { mutableStateListOf<AiModels.HfModel>() }
    var openRepo by remember { mutableStateOf<String?>(null) }
    val repoFiles = remember { mutableStateListOf<AiModels.HfFile>() }
    var status by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(-1f) }

    fun done(file: File) { AiModels.setActive(file); refresh++; onChanged(); status = "${file.name} ist jetzt aktiv." }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = 0f
        status = "Kopiere Modell in die App …"
        Thread {
            val r = runCatching { AiModels.import(context, uri) { p -> ViewUtils.postOnMainThread { importing = p } } }
            ViewUtils.postOnMainThread {
                importing = -1f
                r.onSuccess { done(it) }.onFailure { status = "Import fehlgeschlagen: ${it.message}" }
            }
        }.start()
    }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        status = "Suche auf Hugging Face …"
        openRepo = null
        Thread {
            val r = runCatching { AiModels.search(q) }
            ViewUtils.postOnMainThread {
                results.clear()
                r.onSuccess { results.addAll(it); status = if (it.isEmpty()) "Nichts gefunden." else null }
                    .onFailure { status = "Suche fehlgeschlagen: ${it.message}" }
            }
        }.start()
    }

    fun openFiles(repo: String) {
        if (openRepo == repo) { openRepo = null; return }
        openRepo = repo
        repoFiles.clear()
        status = "Lade Dateiliste …"
        Thread {
            val r = runCatching { AiModels.files(repo) }
            ViewUtils.postOnMainThread {
                r.onSuccess { repoFiles.addAll(it); status = if (it.isEmpty()) "Keine GGUF-Dateien in $repo." else null }
                    .onFailure { status = "Fehler: ${it.message}" }
            }
        }.start()
    }

    Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (importing >= 0f) LinearProgressIndicator(progress = { importing }, modifier = Modifier.fillMaxWidth())
        CadiDownloads.current?.let { f ->
            Text("Lade ${f.name} …", style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { CadiDownloads.progress }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${(CadiDownloads.progress * 100).toInt()} % von ${gb(f.size)}", Modifier.weight(1f))
                TextButton(onClick = { CadiDownloads.cancel = true }) { Text("Abbrechen") }
            }
        }
        CadiDownloads.error?.let { Text("Download: $it", color = MaterialTheme.colorScheme.error) }

        Text("Installiert", fontWeight = FontWeight.Bold)
        if (local.isEmpty()) Text("Noch kein Modell. Lade unten eins oder wähle eine eigene GGUF-Datei.", style = MaterialTheme.typography.bodySmall)
        for (f in local) {
            val isActive = f.absolutePath == active
            Row(
                Modifier.fillMaxWidth()
                    .background(if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                    .clickable { done(f) }.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text((if (isActive) "✓ " else "") + f.name, style = MaterialTheme.typography.bodyMedium)
                    Text(gb(f.length()), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { AiModels.delete(context, f); refresh++; onChanged() }) { Text("Löschen") }
            }
        }
        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = importing < 0f, modifier = Modifier.fillMaxWidth()) {
            Text("Eigene GGUF-Datei wählen …")
        }

        Text("Empfohlen", fontWeight = FontWeight.Bold)
        for (r in AiModels.recommended) {
            val have = AiModels.localFileFor(context, r.file).isFile
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.title)
                    Text(r.note, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(
                    enabled = !have && CadiDownloads.current == null,
                    onClick = { CadiDownloads.start(context, r.file) { done(it) } },
                ) { Text(if (have) "✓" else "Laden") }
            }
        }

        Text("Hugging Face durchsuchen", fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = query, onValueChange = { query = it }, placeholder = { Text("z. B. qwen3 4b, gemma, llama") }, singleLine = true, modifier = Modifier.weight(1f))
            TextButton(onClick = { search() }) { Text("Suchen") }
        }
        for (m in results) {
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).clickable { openFiles(m.id) }.padding(8.dp),
            ) {
                Text(m.id)
                Text("⬇ ${m.downloads}  ♥ ${m.likes}", style = MaterialTheme.typography.bodySmall)
                if (openRepo == m.id) {
                    for (f in repoFiles) {
                        val have = AiModels.localFileFor(context, f).isFile
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${f.name.substringAfterLast('/')} · ${gb(f.size)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(
                                enabled = !have && CadiDownloads.current == null,
                                onClick = { CadiDownloads.start(context, f) { done(it) } },
                            ) { Text(if (have) "✓" else "Laden") }
                        }
                    }
                }
            }
        }
        Text("Tipp: Q4_K_M ist ein guter Kompromiss. Bis ca. 4B läuft flüssig, 7–9B ist deutlich langsamer.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun CadiVoiceTab() {
    val context = LocalContext.current
    val voices = remember { mutableStateListOf<android.speech.tts.Voice>() }
    var selected by remember { mutableStateOf(AiVoice.voiceName) }
    var rate by remember { mutableStateOf(AiVoice.rate) }
    var pitch by remember { mutableStateOf(AiVoice.pitch) }
    LaunchedEffect(Unit) { AiVoice.voices(context) { voices.clear(); voices.addAll(it) } }

    Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Tempo: ${String.format(Locale.GERMANY, "%.2f", rate)}×")
        Slider(value = rate, onValueChange = { rate = it }, onValueChangeFinished = { AiVoice.rate = rate }, valueRange = 0.5f..2f)
        Text("Tonhöhe: ${String.format(Locale.GERMANY, "%.2f", pitch)}")
        Slider(value = pitch, onValueChange = { pitch = it }, onValueChangeFinished = { AiVoice.pitch = pitch }, valueRange = 0.5f..2f)
        OutlinedButton(onClick = { AiVoice.speak(context, "Hey, ich bin Cadi. Schön, dass du da bist! Was drucken wir heute?") }, modifier = Modifier.fillMaxWidth()) { Text("Probe hören") }
        Text("Stimme", fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().clickable { selected = ""; AiVoice.voiceName = "" }.padding(6.dp)) {
            Text((if (selected.isEmpty()) "✓ " else "") + "Standard (Deutsch)")
        }
        if (voices.isEmpty()) Text("Lade Stimmen … Weitere Stimmen gibt es in den Android-Einstellungen unter Sprachausgabe (z. B. Google-Sprachdienste).", style = MaterialTheme.typography.bodySmall)
        voices.forEachIndexed { i, v ->
            Row(
                Modifier.fillMaxWidth()
                    .background(if (v.name == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                    .clickable {
                        selected = v.name
                        AiVoice.voiceName = v.name
                        AiVoice.speak(context, "Hallo, so klinge ich.")
                    }.padding(8.dp),
            ) {
                val kind = if (v.isNetworkConnectionRequired) "online" else "offline"
                Text("Stimme ${i + 1} · ${v.locale.displayCountry} · $kind · Qualität ${v.quality}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun CadiSettingsTab(onChanged: () -> Unit) {
    val context = LocalContext.current
    var engine by remember { mutableStateOf(AiSettings.engine) }
    var handsFree by remember { mutableStateOf(AiVoice.pref(AiVoice.PREF_HANDS_FREE)) }
    var wake by remember { mutableStateOf(AiVoice.pref(AiVoice.PREF_WAKE)) }
    var ctx by remember { mutableStateOf(AiSettings.contextSize.toFloat()) }
    var threads by remember { mutableStateOf(AiSettings.threads.toFloat()) }
    var temp by remember { mutableStateOf(AiSettings.temperature) }
    var maxTok by remember { mutableStateOf(AiSettings.maxTokens.toFloat()) }
    var key by remember { mutableStateOf(AiSettings.geminiKey) }
    var model by remember { mutableStateOf(AiSettings.geminiModel) }
    var picture by remember { mutableStateOf(AiSettings.sendPicture) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val found = remember { mutableStateListOf<String>() }
    var blenderCode by remember { mutableStateOf(CadiBlender.code) }
    var blenderResult by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("KI-Quelle", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, label) in listOf(AiSettings.ENGINE_AUTO to "Automatisch", AiSettings.ENGINE_OFFLINE to "Offline", AiSettings.ENGINE_ONLINE to "Online")) {
                FilterChip(selected = engine == id, onClick = { engine = id; AiSettings.engine = id; onChanged() }, label = { Text(label) })
            }
        }
        Text("Automatisch: Gemini wenn Schlüssel da ist, sonst das Offline-Modell.", style = MaterialTheme.typography.bodySmall)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Freihand (Sprechen & Antworten)", Modifier.weight(1f))
            Switch(checked = handsFree, onCheckedChange = { handsFree = it; AiVoice.setPref(AiVoice.PREF_HANDS_FREE, it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("„Hey Cadi“ hören", Modifier.weight(1f))
            Switch(checked = wake, onCheckedChange = {
                wake = it
                AiVoice.setPref(AiVoice.PREF_WAKE, it)
                (context as? android.app.Activity)?.let { a -> if (it && !AiVoice.hasMic(a)) AiVoice.requestMic(a) }
                CadiLauncher.refresh()
            })
        }

        Text("Offline-Modell", fontWeight = FontWeight.Bold)
        Text("Kontext: ${ctx.toInt()} Tokens")
        Slider(value = ctx, onValueChange = { ctx = (Math.round(it / 1024f) * 1024).toFloat() }, onValueChangeFinished = { AiSettings.contextSize = ctx.toInt() }, valueRange = 2048f..16384f)
        Text("Threads: ${threads.toInt()}")
        Slider(value = threads, onValueChange = { threads = Math.round(it).toFloat() }, onValueChangeFinished = { AiSettings.threads = threads.toInt() }, valueRange = 1f..8f)
        Text("Kreativität: ${String.format(Locale.GERMANY, "%.2f", temp)}")
        Slider(value = temp, onValueChange = { temp = it }, onValueChangeFinished = { AiSettings.temperature = temp }, valueRange = 0f..1.2f)
        Text("Max. Antwortlänge: ${maxTok.toInt()} Tokens")
        Slider(value = maxTok, onValueChange = { maxTok = (Math.round(it / 64f) * 64).toFloat() }, onValueChangeFinished = { AiSettings.maxTokens = maxTok.toInt() }, valueRange = 128f..2048f)

        Text("Online (Google Gemini)", fontWeight = FontWeight.Bold)
        OutlinedTextField(value = key, onValueChange = { key = it; AiSettings.geminiKey = it; onChanged() }, label = { Text("API-Schlüssel") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = model, onValueChange = { model = it; AiSettings.geminiModel = it }, label = { Text("Modell") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedButton(
            enabled = key.isNotBlank() && !testing,
            onClick = {
                testing = true; result = "Ich teste die Verbindung …"
                Thread {
                    val r = runCatching {
                        val all = CadiGemini.models()
                        CadiGemini.chat("Antworte mit einem Wort.", listOf(AiBrain.Turn(true, "Sag Hallo."))) { true }
                        all
                    }
                    ViewUtils.postOnMainThread {
                        testing = false
                        r.onSuccess { found.clear(); found.addAll(it.take(8)); result = "Verbindung steht. Verfügbare Modelle:" }
                            .onFailure { result = it.message ?: "Keine Verbindung" }
                    }
                }.start()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Verbindung testen & Modelle zeigen") }
        result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        for (name in found) FilterChip(selected = model == name, onClick = { model = name; AiSettings.geminiModel = name }, label = { Text(name) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bild vom Modell mitsenden (damit Cadi es erkennt)", Modifier.weight(1f))
            Switch(checked = picture, onCheckedChange = { picture = it; AiSettings.sendPicture = it })
        }
        Text("Online gehen deine Nachrichten, die Maße und das Bild an Google. Im Gratis-Tarif darf Google sie zur Verbesserung nutzen.", style = MaterialTheme.typography.bodySmall)
        Text("Kostenloser Schlüssel: aistudio.google.com/apikey", style = MaterialTheme.typography.bodySmall)

        Text("Blender", fontWeight = FontWeight.Bold)
        Text("Mit Blender baut Cadi runde Kanten, Text und freie Formen (braucht zusätzlich Gemini). Installiere in Blender das Add-on cadi_blender.py und trag hier den Zugangscode ein, der dort steht.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = blenderCode,
            onValueChange = { v -> blenderCode = v.filter { it.isDigit() }.take(8); CadiBlender.code = blenderCode; blenderResult = null },
            label = { Text("Zugangscode (8 Ziffern)") }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            enabled = blenderCode.length == 8,
            onClick = {
                blenderResult = "Ich frage Blender …"
                CadiBlender.askForNotifications(context as? android.app.Activity)
                Thread {
                    val problem = CadiBlender.test(context)
                    ViewUtils.postOnMainThread { blenderResult = problem ?: "Blender ist verbunden." }
                }.start()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Blender-Verbindung testen") }
        blenderResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
