package org.marareih.haolei.ui.progress

import org.marareih.haolei.ui.components.HaoleiCenterTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.marareih.haolei.data.repository.LearningRepository
import org.marareih.haolei.data.repository.LearningStats
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.components.HaoleiCard
import org.marareih.haolei.ui.components.SectionHeader
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject

data class ProgressUiState(val stats: LearningStats = LearningStats(), val dailyGoal: Int = UserPreferencesRepository.DEFAULT_DAILY_GOAL)

@HiltViewModel
class ProgressViewModel @Inject constructor(
    learning: LearningRepository,
    preferences: UserPreferencesRepository,
) : ViewModel() {
    val state: StateFlow<ProgressUiState> = combine(learning.observeStats(), preferences.dailyGoalFlow) { stats, goal ->
        ProgressUiState(stats, goal)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProgressUiState())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(
    onBackClick: () -> Unit,
    viewModel: ProgressViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stats = state.stats

    HaoleiScaffold(
        topBar = {
            HaoleiCenterTopAppBar(
                title = { Text("Your progress", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBackClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        if (stats.totalReviews == 0 && stats.totalSessions == 0) {
            EmptyState(
                icon = Icons.Default.BarChart,
                title = "No practice yet",
                message = "Finish a flashcard session and your streak, activity and mastery levels will appear here.",
                modifier = Modifier.padding(padding),
            )
            return@HaoleiScaffold
        }
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile("Current streak", "${stats.currentStreak}", "days", Modifier.weight(1f))
                StatTile("Longest streak", "${stats.longestStreak}", "days", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile("Words studied", "${stats.studied}", null, Modifier.weight(1f))
                StatTile("Due now", "${stats.dueNow}", null, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile("Sessions", "${stats.totalSessions}", null, Modifier.weight(1f))
                StatTile("Cards answered", "${stats.totalReviews}", null, Modifier.weight(1f))
            }

            Column {
                SectionHeader("Last 7 days")
                HaoleiCard { WeeklyChart(stats, goal = state.dailyGoal) }
            }

            Column {
                SectionHeader("Mastery")
                HaoleiCard { MasteryBreakdown(stats) }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, unit: String?, modifier: Modifier = Modifier) {
    HaoleiCard(modifier = modifier.semantics(mergeDescendants = true) { contentDescription = "$label: $value ${unit.orEmpty()}" }) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            unit?.let { Text(" $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp)) }
        }
    }
}

@Composable
private fun WeeklyChart(stats: LearningStats, goal: Int) {
    val days = stats.lastSevenDays
    val max = maxOf(days.maxOfOrNull { it.cards } ?: 0, goal, 1)
    Row(
        modifier = Modifier.fillMaxWidth().height(170.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom,
    ) {
        days.forEach { day ->
            val fraction = day.cards.toFloat() / max
            val label = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) { contentDescription = "$label: ${day.cards} cards" },
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text("${day.cards}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width(20.dp)
                        // A day with no cards shows a hairline so the axis stays readable, but is not drawn as activity.
                        .height((110f * fraction).coerceAtLeast(2f).dp)
                        .background(
                            if (day.cards >= goal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = if (day.cards == 0) 0.2f else 0.6f),
                            RoundedCornerShape(4.dp),
                        ),
                )
                Spacer(Modifier.height(6.dp))
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("Solid bars reached your daily goal of $goal cards.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun MasteryBreakdown(stats: LearningStats) {
    val rows = listOf(
        Triple("Mastered", stats.mastered, Color(0xFF10B981)),
        Triple("Familiar", stats.familiar, Color(0xFF3B82F6)),
        Triple("Learning", stats.learning, Color(0xFFF59E0B)),
    )
    val total = rows.sumOf { it.second }.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth().height(12.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f), RoundedCornerShape(6.dp))) {
            rows.forEach { (_, count, color) ->
                if (count > 0) Box(modifier = Modifier.weight(count.toFloat() / total).fillMaxHeight().background(color))
            }
        }
        rows.forEach { (label, count, color) ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(modifier = Modifier.size(12.dp), shape = RoundedCornerShape(3.dp), color = color) {}
                    Spacer(Modifier.width(12.dp))
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
                Text("$count", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}
