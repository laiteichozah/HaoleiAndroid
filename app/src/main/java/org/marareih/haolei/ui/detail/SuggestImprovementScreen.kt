package org.marareih.haolei.ui.detail

import org.marareih.haolei.ui.components.haoleiTextFieldColors
import org.marareih.haolei.ui.components.HaoleiFieldShape
import org.marareih.haolei.ui.components.HaoleiTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.marareih.haolei.data.repository.SuggestionField
import org.marareih.haolei.data.repository.SuggestionValidator
import org.marareih.haolei.ui.components.EmptyState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestImprovementScreen(
    onBackClick: () -> Unit,
    viewModel: SuggestImprovementViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // rememberSaveable: what the user typed survives rotation *and* the process being killed.
    var mara by rememberSaveable { mutableStateOf("") }
    var definition by rememberSaveable { mutableStateOf("") }
    var example by rememberSaveable { mutableStateOf("") }
    var prefilled by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.entry) {
        val entry = state.entry
        if (entry != null && !prefilled) {
            mara = entry.maraWord
            prefilled = true
        }
    }

    HaoleiScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            HaoleiTopAppBar(
                title = { Text("Suggest an improvement") },
                navigationIcon = { IconButton(onClick = onBackClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        state.doneMessage?.let { message ->
            EmptyState(
                icon = Icons.Default.CheckCircle,
                title = "Thank you",
                message = message,
                modifier = Modifier.padding(padding),
                action = { Button(onClick = onBackClick) { Text("Done") } },
            )
            return@HaoleiScaffold
        }
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val entry = state.entry
            if (!state.loading && entry == null) {
                Text("This word is no longer in the dictionary, so it can't be corrected.", color = MaterialTheme.colorScheme.error)
                return@Column
            }

            Text(
                text = "Suggesting an improvement for “${entry?.englishWord.orEmpty()}”. Suggestions are reviewed before they reach the dictionary.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.banner?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            OutlinedTextField(
                shape = HaoleiFieldShape,
                colors = haoleiTextFieldColors(),
                value = entry?.englishWord.orEmpty(),
                onValueChange = {},
                readOnly = true,
                label = { Text("English word") },
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                shape = HaoleiFieldShape,
                colors = haoleiTextFieldColors(),
                value = mara,
                onValueChange = { mara = it },
                label = { Text("Mara word(s) *") },
                supportingText = { Text(state.errors[SuggestionField.MARA_WORD] ?: "Separate several translations with commas.") },
                isError = SuggestionField.MARA_WORD in state.errors,
                enabled = !state.submitting,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                shape = HaoleiFieldShape,
                colors = haoleiTextFieldColors(),
                value = definition,
                onValueChange = { definition = it },
                label = { Text("Meaning or correction *") },
                supportingText = {
                    Text(state.errors[SuggestionField.DEFINITION] ?: "${definition.trim().length}/${SuggestionValidator.MAX_DEFINITION}")
                },
                isError = SuggestionField.DEFINITION in state.errors,
                enabled = !state.submitting,
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                shape = HaoleiFieldShape,
                colors = haoleiTextFieldColors(),
                value = example,
                onValueChange = { example = it },
                label = { Text("Example sentence (optional)") },
                supportingText = { state.errors[SuggestionField.EXAMPLE]?.let { Text(it) } },
                isError = SuggestionField.EXAMPLE in state.errors,
                enabled = !state.submitting,
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = { viewModel.submit(mara, definition, example) },
                enabled = !state.submitting && entry != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.submitting) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                } else {
                    Text("Submit suggestion")
                }
            }
        }
    }
}
