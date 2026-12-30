package org.marareih.haolei.ui.learn

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import org.marareih.haolei.ui.theme.HaoleiSerif
import org.marareih.haolei.ui.components.TagPill
import org.marareih.haolei.ui.components.QuoteBlock
import org.marareih.haolei.ui.components.IconBadge
import org.marareih.haolei.ui.components.CardTone
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material3.FilledTonalButton
import org.marareih.haolei.ui.components.HaoleiCenterTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import org.marareih.haolei.ui.components.SectionHeader
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.repository.StudyMode
import org.marareih.haolei.domain.learning.ReviewGrade
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.ListField
import org.marareih.haolei.ui.components.HaoleiCard
import org.marareih.haolei.ui.model.headwordFor
import org.marareih.haolei.ui.model.translationFor
import org.marareih.haolei.ui.theme.LocalReduceMotion
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnScreen(
    onNavigateToProgress: () -> Unit,
    viewModel: LearnViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissNotice()
        }
    }
    BackHandler(enabled = state.phase == LearnPhase.STUDYING) { viewModel.leaveSession() }

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            HaoleiCenterTopAppBar(
                title = { Text("Learn") },
                actions = {
                    if (state.stats.currentStreak > 0) {
                        Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Text(
                            "${state.stats.currentStreak}",
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { contentDescription = "${state.stats.currentStreak} day streak" },
                        )
                    }
                    IconButton(onClick = onNavigateToProgress) { Icon(Icons.Default.BarChart, contentDescription = "View progress") }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (state.phase) {
                LearnPhase.LOADING -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                LearnPhase.OVERVIEW -> Overview(state, onStart = viewModel::startSession, onStartList = viewModel::startListSession)
                LearnPhase.STUDYING -> Studying(state, onAnswer = viewModel::answer, onLeave = viewModel::leaveSession)
                LearnPhase.FINISHED -> Summary(state, onPractiseMissed = viewModel::practiseMissed, onDone = viewModel::leaveSession)
            }
        }
    }
}

@Composable
internal fun Overview(state: LearnUiState, onStart: (StudyMode) -> Unit, onStartList: (Long) -> Unit) {
    val stats = state.stats
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TodayCard(state)

        StudyOption(
            icon = Icons.Default.School,
            title = "Daily review",
            subtitle = when {
                stats.dueNow > 0 -> "${stats.dueNow} due for review, plus up to ${state.newWordsPerSession} new words"
                else -> "Nothing due. Learn up to ${state.newWordsPerSession} new words"
            },
            action = "Start",
            enabled = true,
            onClick = { onStart(StudyMode.DAILY) },
        )
        StudyOption(
            icon = Icons.Default.Favorite,
            title = "Favorites",
            subtitle = if (state.favoriteCount == 0) "Save words with the heart to practise them here" else if (state.favoriteCount == 1) "1 saved word" else "${state.favoriteCount} saved words",
            action = "Practise",
            enabled = state.favoriteCount > 0,
            onClick = { onStart(StudyMode.FAVORITES) },
        )
        StudyOption(
            icon = Icons.Default.Replay,
            title = "Missed words",
            subtitle = "Words you got wrong last time",
            action = "Review",
            enabled = stats.studied > 0,
            onClick = { onStart(StudyMode.MISSED) },
        )
        if (state.lists.isNotEmpty()) {
            SectionHeader(title = "Your lists")
            state.lists.forEach { list ->
                StudyOption(
                    icon = Icons.AutoMirrored.Filled.PlaylistAddCheck,
                    title = list.name,
                    subtitle = if (list.itemCount == 1) "1 word" else "${list.itemCount} words",
                    action = "Practise",
                    enabled = list.itemCount > 0,
                    onClick = { onStartList(list.id) },
                )
            }
        }
    }
}

@Composable
private fun TodayCard(state: LearnUiState) {
    val stats = state.stats
    val goal = state.dailyGoal.coerceAtLeast(1)
    val progress = (stats.reviewsToday.toFloat() / goal).coerceIn(0f, 1f)
    val scheme = MaterialTheme.colorScheme
    HaoleiCard(tone = CardTone.Accent, cornerRadius = 28.dp, contentPadding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(88.dp)) {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = "Daily goal ${(progress * 100).roundToInt()} percent" },
                    strokeWidth = 8.dp,
                    color = scheme.primary,
                    trackColor = scheme.onPrimaryContainer.copy(alpha = 0.14f),
                    strokeCap = StrokeCap.Round,
                )
                Text("${stats.reviewsToday}", style = MaterialTheme.typography.headlineMedium, color = scheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Today", style = MaterialTheme.typography.headlineSmall, color = scheme.onPrimaryContainer)
                Text(
                    "${stats.reviewsToday} of ${state.dailyGoal} cards",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.background(scheme.tertiary.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = scheme.tertiary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Streak ${stats.currentStreak} ${if (stats.currentStreak == 1) "day" else "days"} · best ${stats.longestStreak}",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun StudyOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, action: String, enabled: Boolean, onClick: () -> Unit) {
    HaoleiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, size = 48.dp)
            Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(onClick = onClick, enabled = enabled) { Text(action) }
        }
    }
}

@Composable
internal fun Studying(state: LearnUiState, onAnswer: (Int, ReviewGrade) -> Unit, onLeave: () -> Unit) {
    val session = state.session ?: return
    val card = state.currentCard ?: return
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Card ${session.index + 1} of ${session.total}", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { session.answered.toFloat() / session.total.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
            IconButton(onClick = onLeave) { Icon(Icons.Default.Close, contentDescription = "End session") }
        }
        Spacer(Modifier.height(16.dp))
        // Keyed by card id: each card gets fresh flip/drag state instead of inheriting the previous card's.
        key(card.entry.id) {
            Flashcard(card = card, lang = state.lang, onAnswer = { grade -> onAnswer(card.entry.id, grade) })
        }
    }
}

@Composable
private fun Flashcard(card: EntryWithMeanings, lang: DictLang, onAnswer: (ReviewGrade) -> Unit) {
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    var flipped by remember { mutableStateOf(false) }
    var answered by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 350),
        label = "flip",
    )
    val offsetX = remember { Animatable(0f) }
    val density = LocalDensity.current
    val commit = with(density) { 110.dp.toPx() }

    fun answer(grade: ReviewGrade) {
        if (answered) return // a swipe and a button press in the same instant must count once
        answered = true
        onAnswer(grade)
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 260.dp, max = 460.dp)) {
            val width = constraints.maxWidth.toFloat()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                    .graphicsLayer {
                        rotationZ = offsetX.value / width * 8f
                        rotationY = rotation
                        cameraDistance = 12 * density.density
                    }
                    .semantics {
                        stateDescription = if (flipped) "Answer shown" else "Question shown"
                    }
                    .clickable(onClickLabel = if (flipped) "Show question" else "Show answer", role = Role.Button) { flipped = !flipped }
                    .horizontalDrag(
                        onDrag = { delta -> scope.launch { offsetX.snapTo(offsetX.value + delta) } },
                        onEnd = {
                            scope.launch {
                                val x = offsetX.value
                                when {
                                    x > commit -> { offsetX.animateTo(width, tween(if (reduceMotion) 0 else 180)); answer(ReviewGrade.GOT_IT) }
                                    x < -commit -> { offsetX.animateTo(-width, tween(if (reduceMotion) 0 else 180)); answer(ReviewGrade.MISSED) }
                                    else -> offsetX.animateTo(0f, tween(if (reduceMotion) 0 else 150))
                                }
                            }
                        },
                    ),
            ) {
                val swipeTint = (abs(offsetX.value) / commit).coerceIn(0f, 1f) * 0.25f
                val tintColor = if (offsetX.value >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                if (rotation <= 90f) {
                    CardFace(tint = tintColor.copy(alpha = swipeTint)) { Front(card, lang) }
                } else {
                    CardFace(tint = tintColor.copy(alpha = swipeTint), tone = CardTone.Raised, modifier = Modifier.graphicsLayer { rotationY = 180f }) { Back(card, lang) }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        if (!flipped) {
            Button(onClick = { flipped = true }, modifier = Modifier.fillMaxWidth()) { Text("Show answer") }
            Text("or swipe: right = got it, left = missed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { answer(ReviewGrade.MISSED) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Missed it")
                }
                Button(onClick = { answer(ReviewGrade.GOT_IT) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Got it")
                }
            }
        }
    }
}

/** Horizontal drag that works alongside the tap-to-flip click. */
private fun Modifier.horizontalDrag(onDrag: (Float) -> Unit, onEnd: () -> Unit): Modifier =
    pointerInput(Unit) {
        detectHorizontalDragGestures(onDragEnd = onEnd, onDragCancel = onEnd) { change, amount ->
            change.consume()
            onDrag(amount)
        }
    }

@Composable
private fun CardFace(tint: Color, modifier: Modifier = Modifier, tone: CardTone = CardTone.Accent, content: @Composable () -> Unit) {
    HaoleiCard(modifier = modifier.fillMaxSize(), tone = tone, cornerRadius = 32.dp, contentPadding = 0.dp) {
        // The tint grows with the swipe distance: the theme colour for "got it", red for "missed".
        Box(modifier = Modifier.fillMaxSize().background(tint).padding(24.dp), contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun Front(card: EntryWithMeanings, lang: DictLang) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TagPill(if (lang == DictLang.EN) "ENGLISH" else "MARA", color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Text(
            card.entry.headwordFor(lang),
            style = MaterialTheme.typography.displayMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            textAlign = TextAlign.Center,
        )
        card.entry.displayPartOfSpeech?.let {
            Text(it.lowercase(), style = MaterialTheme.typography.bodyLarge, fontFamily = HaoleiSerif, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.tertiary)
        }
        Spacer(Modifier.height(18.dp))
        Text("Tap the card to reveal", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
    }
}

@Composable
private fun Back(card: EntryWithMeanings, lang: DictLang) {
    val meaning = card.meanings.firstOrNull()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
        TagPill(if (lang == DictLang.EN) "MARA" else "ENGLISH", color = MaterialTheme.colorScheme.primary)
        Text(card.entry.translationFor(lang), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        meaning?.definition?.let { Text(it, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
        ListField.parseExamples(meaning?.exampleSentence).firstOrNull()?.let { QuoteBlock("“$it”", modifier = Modifier.padding(top = 4.dp)) }
    }
}

@Composable
internal fun Summary(state: LearnUiState, onPractiseMissed: () -> Unit, onDone: () -> Unit) {
    val session = state.session ?: return
    val missed = session.missed.size
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconBadge(Icons.Default.EmojiEvents, size = 96.dp, tint = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.height(20.dp))
        Text("Session complete", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text("${session.correct} of ${session.total} correct", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        if (state.stats.currentStreak > 0) {
            Text("${state.stats.currentStreak}-day streak", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(28.dp))
        if (missed > 0) {
            Button(onClick = onPractiseMissed, modifier = Modifier.fillMaxWidth()) { Text("Practise $missed missed ${if (missed == 1) "word" else "words"}") }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}
