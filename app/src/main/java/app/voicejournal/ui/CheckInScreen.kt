@file:OptIn(ExperimentalLayoutApi::class)

package app.voicejournal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.checkin.CheckIns
import app.voicejournal.data.CheckIn
import app.voicejournal.data.CheckInSource
import app.voicejournal.data.FeelingWheel
import app.voicejournal.data.FeelingWords
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

val BodyPlaces = listOf("Jaw", "Chest", "Shoulders", "Stomach", "Head", "None")

/** Intensity colour: soft sage at 0, warm coral at 10. */
fun intensityColor(i: Int): Color = lerp(Color(0xFF8FB8AE), Color(0xFFE0603F), i / 10f)

/**
 * The quick check-in. Step one is the feelings picker (or a typed word); step two
 * is body, intensity and optional context on one screen, then Save.
 */
@Composable
fun CheckInScreen(app: JournalApp, promptId: Long?, onDone: () -> Unit) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    // Saved across rotation; an ArrayList of strings is saveable as is.
    var path by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var typingText by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var otherBody by rememberSaveable { mutableStateOf("") }
    var intensity by rememberSaveable { mutableIntStateOf(-1) }
    var note by rememberSaveable { mutableStateOf("") }
    // -1 until known, so a fast tap can't use the easy skip when only the held one is allowed.
    var skips by remember { mutableIntStateOf(-1) }
    // Save and skip each act once, even on a double tap.
    var finished by remember { mutableStateOf(false) }
    LaunchedEffect(promptId) { if (promptId != null) skips = CheckIns.skipsToday(context) }

    val feeling = typed ?: path?.lastOrNull()
    val rightHanded by app.settings.rightHanded.collectAsStateWithLifecycle()
    // Back from step two returns to the picker.
    BackHandler(enabled = feeling != null) { path = null; typed = null }

    fun useTyped() {
        val w = typingText.trim().ifBlank { return }
        val found = FeelingWheel.locate(w)
        if (found != null) {
            path = arrayListOf(found.first).apply { found.second?.let(::add); found.third?.let(::add) }
            typed = null
        } else {
            typed = w.replaceFirstChar { it.uppercase() }
            path = null
        }
        typing = false
    }

    fun save() {
        if (finished) return
        val p = path
        val places = (body.filter { it != "Other" } + listOfNotNull(otherBody.trim().takeIf { "Other" in body && it.isNotEmpty() }))
        val entry = CheckIn(
            createdAt = System.currentTimeMillis(),
            feeling = feeling ?: return,
            core = p?.getOrNull(0), middle = p?.getOrNull(1), outer = p?.getOrNull(2),
            body = places.joinToString(", ") { it.lowercase() },
            intensity = intensity.takeIf { it >= 0 } ?: return,
            context = note.trim(),
            source = if (promptId != null) CheckInSource.PROMPT else CheckInSource.MANUAL,
            promptId = promptId,
        )
        finished = true
        app.scope.launch { CheckIns.save(context, entry) }
        onDone()
    }

    JournalBackground {
        Column(Modifier.fillMaxSize().imePadding()) {
            BackHeader(onBack = onDone, title = "Check in") {
                if (promptId != null && skips >= 0) SkipButton(skips) {
                    if (!finished) {
                        finished = true
                        app.scope.launch { CheckIns.decline(context, promptId) }
                        onDone()
                    }
                }
            }
            if (feeling == null) {
                Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                    Text(
                        "How do you feel right now?",
                        style = MaterialTheme.typography.headlineSmall, color = c.primary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                    if (typing) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = typingText, onValueChange = { typingText = it.take(40) },
                                placeholder = { Text("One word") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.None),
                                keyboardActions = KeyboardActions(onDone = { useTyped() }),
                                shape = CircleShape, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = ::useTyped, enabled = typingText.isNotBlank()) { Text("Use") }
                        }
                        // Wheel words that fit what's typed, so everyday words still land on the wheel.
                        val ideas = remember(typingText) { FeelingWords.suggest(typingText) }
                        if (ideas.isNotEmpty()) {
                            FlowRow(
                                Modifier.padding(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ideas.forEach { word ->
                                    Pill(word, selected = false, onClick = { typingText = word; useTyped() })
                                }
                            }
                            ideas.firstOrNull()?.let { FeelingWords.meanings[it] }?.let { m ->
                                Text("${ideas.first()}: $m", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                            }
                        }
                    } else {
                        Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Pill("Type a word instead", selected = false, onClick = { typing = true }, leading = Icons.Outlined.Keyboard)
                        }
                    }
                    FeelingPicker(Modifier.fillMaxWidth().weight(1f), rightHanded = rightHanded) { core, middle, outer ->
                        path = arrayListOf(core).apply { middle?.let(::add); outer?.let(::add) }
                        typed = null
                    }
                }
            } else {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                ) {
                    FeelingSummary(feeling, path, onChange = { path = null; typed = null })

                    SectionLabel("Where in your body", Modifier.padding(start = 6.dp, top = 24.dp, bottom = 10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        (BodyPlaces + "Other").forEach { place ->
                            val on = place in body
                            Pill(place, selected = on, onClick = {
                                body = ArrayList(when {
                                    on -> body - place
                                    place == "None" -> listOf("None")
                                    else -> body - "None" + place
                                })
                            })
                        }
                    }
                    if ("Other" in body) {
                        OutlinedTextField(
                            value = otherBody, onValueChange = { otherBody = it.take(40) },
                            placeholder = { Text("Where?") }, singleLine = true, shape = CircleShape,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        )
                    }

                    SectionLabel("Intensity", Modifier.padding(start = 6.dp, top = 24.dp, bottom = 4.dp))
                    IntensitySlider(intensity) { intensity = it }

                    SectionLabel("Context (optional)", Modifier.padding(start = 6.dp, top = 20.dp, bottom = 10.dp))
                    OutlinedTextField(
                        value = note, onValueChange = { note = it.take(300) },
                        placeholder = { Text("Who you're with, what you're doing") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(24.dp))
                }
                Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp, 8.dp, 20.dp, 16.dp)) {
                    val ready = intensity >= 0
                    Surface(
                        onClick = ::save, enabled = ready, shape = CircleShape,
                        color = if (ready) c.tertiary else c.surfaceContainer,
                        contentColor = if (ready) c.onTertiary else c.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().height(58.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(if (ready) "Save" else "Set the intensity to save", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeelingSummary(feeling: String, path: List<String>?, onChange: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val color = feelingColor(path?.firstOrNull())
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Box(Modifier.size(18.dp).clip(CircleShape).background(color ?: c.surfaceContainerHigh))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(feeling, style = MaterialTheme.typography.headlineMedium, color = c.primary)
            if (path != null && path.size > 1) {
                Text(path.dropLast(1).joinToString("  ›  "), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }
        }
        TextButton(onClick = onChange) { Text("Change") }
    }
}

@Composable
fun IntensitySlider(value: Int, onChange: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val set = value >= 0
    // While unset, the thumb rests at 5. Slider stays silent when a touch doesn't
    // move it, so picking 5 first is only caught when the touch ends.
    var thumb by remember(value) { mutableIntStateOf(if (set) value else 5) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (set) "$value" else "–",
            style = MaterialTheme.typography.displaySmall,
            color = if (set) intensityColor(value) else c.onSurfaceVariant,
            modifier = Modifier.width(56.dp).padding(start = 6.dp),
        )
        Column(Modifier.weight(1f)) {
            Slider(
                value = if (set) value.toFloat() else 5f,
                onValueChange = { thumb = Math.round(it); onChange(thumb) },
                onValueChangeFinished = { onChange(thumb) },
                valueRange = 0f..10f, steps = 9,
                colors = SliderDefaults.colors(
                    thumbColor = if (set) intensityColor(value) else c.outline,
                    activeTrackColor = if (set) intensityColor(value) else c.outlineVariant,
                    inactiveTrackColor = c.surfaceContainer,
                ),
            )
            Row {
                Text("0 barely", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("10 overwhelming", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            }
        }
    }
}

/**
 * Skip for a prompted check-in. Easy while skips are left today; once the
 * notification has run out of skips, it has to be held for three seconds.
 */
@Composable
private fun SkipButton(skipsToday: Int, onSkip: () -> Unit) {
    val c = MaterialTheme.colorScheme
    if (skipsToday < CheckIns.MAX_NOTIFICATION_SKIPS) {
        TextButton(onClick = onSkip) { Text("I'm busy", color = c.onSurfaceVariant) }
        return
    }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    Surface(shape = CircleShape, color = c.surfaceContainer) {
        Box(
            Modifier.height(40.dp).pointerInput(Unit) {
                detectTapGestures(onPress = {
                    job = scope.launch {
                        progress.animateTo(1f, tween(3000, easing = LinearEasing))
                        onSkip()
                    }
                    tryAwaitRelease()
                    if (progress.value < 1f) {
                        job?.cancel()
                        scope.launch { progress.snapTo(0f) }
                    }
                })
            },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxHeight().width(150.dp * progress.value).background(c.tertiary.copy(alpha = 0.35f)))
            Text("Hold 3 s to skip", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp).width(118.dp))
        }
    }
}
