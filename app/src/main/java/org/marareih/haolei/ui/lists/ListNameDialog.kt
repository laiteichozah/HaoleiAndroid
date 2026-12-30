package org.marareih.haolei.ui.lists

import org.marareih.haolei.ui.components.haoleiTextFieldColors
import org.marareih.haolei.ui.components.HaoleiFieldShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import kotlinx.coroutines.launch
import org.marareih.haolei.data.repository.InvalidListNameException
import org.marareih.haolei.data.repository.WordListRepository

/**
 * Asks for a list name. [onConfirm] does the work and returns an error message for the user, or null on success;
 * the dialog stays open and shows the message until the name is accepted, so typing is never lost.
 */
@Composable
fun ListNameDialog(
    title: String,
    confirmLabel: String,
    onConfirm: suspend (String) -> String?,
    onDismiss: () -> Unit,
    initialName: String = "",
) {
    var text by rememberSaveable { mutableStateOf(initialName) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun submit() {
        if (busy || text.isBlank()) return
        busy = true
        scope.launch {
            val problem = onConfirm(text)
            busy = false
            if (problem == null) onDismiss() else error = problem
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                shape = HaoleiFieldShape,
                colors = haoleiTextFieldColors(),
                value = text,
                onValueChange = { text = it.take(WordListRepository.MAX_NAME_LENGTH + 20); error = null },
                label = { Text("List name") },
                singleLine = true,
                isError = error != null,
                supportingText = { Text(error ?: "Up to ${WordListRepository.MAX_NAME_LENGTH} characters") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = ::submit, enabled = !busy && text.isNotBlank()) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Runs a list-name operation and turns the repository's validation failure into the message shown in the dialog. */
internal suspend inline fun nameProblem(block: () -> Unit): String? =
    try {
        block()
        null
    } catch (e: InvalidListNameException) {
        e.message
    }
