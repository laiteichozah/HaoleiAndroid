package org.marareih.haolei.data.repository

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import org.marareih.haolei.data.local.PendingSuggestion
import org.marareih.haolei.data.local.SuggestionStatus
import org.marareih.haolei.data.local.UserDataDao
import org.marareih.haolei.data.remote.DictionaryRemote
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.data.remote.SuggestionSubmission
import org.marareih.haolei.domain.text.TextNormalizer
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** What the user typed in the "Suggest improvement" form. */
data class SuggestionDraft(
    val entryId: Int?,
    val englishWord: String,
    val maraWord: String,
    val definition: String,
    val exampleSentence: String?,
)

enum class SuggestionField { ENGLISH_WORD, MARA_WORD, DEFINITION, EXAMPLE }

object SuggestionValidator {
    /** The dictionary server's own limit for a word (`english_word`, `mara_word`, `source_word`). */
    const val MAX_WORD = 120
    const val MAX_DEFINITION = 2000
    const val MAX_EXAMPLE = 1000

    /** Field -> message for every problem; empty means valid. */
    fun validate(draft: SuggestionDraft): Map<SuggestionField, String> {
        val errors = LinkedHashMap<SuggestionField, String>()
        val english = TextNormalizer.clean(draft.englishWord)
        val mara = TextNormalizer.clean(draft.maraWord)
        val definition = TextNormalizer.clean(draft.definition)
        if (english.isEmpty()) errors[SuggestionField.ENGLISH_WORD] = "The English word is required."
        else if (english.length > MAX_WORD) errors[SuggestionField.ENGLISH_WORD] = "Keep the English word under $MAX_WORD characters."
        if (mara.isEmpty()) errors[SuggestionField.MARA_WORD] = "The Mara word is required."
        else if (mara.length > MAX_WORD) errors[SuggestionField.MARA_WORD] = "Keep the Mara word under $MAX_WORD characters."
        if (definition.length < 3) errors[SuggestionField.DEFINITION] = "Describe the meaning or correction (at least 3 characters)."
        else if (definition.length > MAX_DEFINITION) errors[SuggestionField.DEFINITION] = "Keep the meaning under $MAX_DEFINITION characters."
        if ((draft.exampleSentence?.trim()?.length ?: 0) > MAX_EXAMPLE) errors[SuggestionField.EXAMPLE] = "Keep the example under $MAX_EXAMPLE characters."
        return errors
    }
}

sealed interface SubmitResult {
    /** The server confirmed receipt. Only this may be presented to the user as "submitted". */
    data object Sent : SubmitResult

    /** Stored on the device; it will be sent automatically when the network allows. */
    data object Queued : SubmitResult

    data class Invalid(val errors: Map<SuggestionField, String>) : SubmitResult
    data object Duplicate : SubmitResult

    /** The server refused it; nothing was queued, the user's text is still in the form. */
    data class Rejected(val message: String) : SubmitResult
}

/** Schedules the background sender. A seam so the repository can be tested without WorkManager. */
interface SuggestionFlushScheduler {
    fun schedule()
}

@Singleton
class WorkManagerSuggestionScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : SuggestionFlushScheduler {
    override fun schedule() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            FLUSH_WORK,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SuggestionFlushWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
                .build(),
        )
    }

    private companion object {
        const val FLUSH_WORK = "suggestions_flush"
    }
}

@Singleton
class SuggestionRepository @Inject constructor(
    private val dao: UserDataDao,
    private val remote: DictionaryRemote,
    private val scheduler: SuggestionFlushScheduler,
) {
    fun observePendingCount(): Flow<Int> = dao.observePendingSuggestionCount()

    suspend fun submit(draft: SuggestionDraft): SubmitResult {
        val errors = SuggestionValidator.validate(draft)
        if (errors.isNotEmpty()) return SubmitResult.Invalid(errors)

        val clean = PendingSuggestion(
            entryId = draft.entryId,
            englishWord = TextNormalizer.clean(draft.englishWord),
            maraWord = TextNormalizer.clean(draft.maraWord),
            definition = TextNormalizer.clean(draft.definition),
            exampleSentence = draft.exampleSentence?.trim()?.takeIf { it.isNotEmpty() },
        )
        if (dao.countIdenticalSuggestions(clean.englishWord, clean.maraWord, clean.definition) > 0) return SubmitResult.Duplicate

        // Persist BEFORE sending: if the process dies or the network drops mid-request, the text is not lost.
        val id = dao.insertSuggestion(clean)
        return when (val outcome = send(clean.copy(id = id))) {
            SendOutcome.Sent -> SubmitResult.Sent
            SendOutcome.Retry -> {
                scheduleFlush()
                SubmitResult.Queued
            }
            is SendOutcome.Refused -> {
                dao.deleteSuggestion(id)
                SubmitResult.Rejected(outcome.message)
            }
        }
    }

    /** Sends everything queued. Used by the background worker. Returns true if the queue is empty afterwards. */
    suspend fun flushQueue(): Boolean {
        dao.resetInterruptedSuggestions()
        dao.deleteOldFailedSuggestions(olderThan = System.currentTimeMillis() - FAILED_RETENTION_MS)
        for (item in dao.suggestionsToSend(FLUSH_BATCH)) {
            when (send(item)) {
                SendOutcome.Retry -> return false // the network is the problem; stop instead of hammering the server
                else -> Unit
            }
        }
        return dao.suggestionsToSend(1).isEmpty()
    }

    private sealed interface SendOutcome {
        data object Sent : SendOutcome
        data object Retry : SendOutcome
        data class Refused(val message: String) : SendOutcome
    }

    private suspend fun send(item: PendingSuggestion): SendOutcome {
        dao.updateSuggestion(item.copy(status = SuggestionStatus.SENDING.name))
        val result = remote.submitSuggestion(
            SuggestionSubmission(item.englishWord, item.maraWord, item.definition, item.exampleSentence)
        )
        return when (result) {
            is RemoteResult.Success -> {
                dao.deleteSuggestion(item.id)
                SendOutcome.Sent
            }
            is RemoteResult.Failure -> {
                val error = result.error
                if (error.retryable) {
                    val attempts = item.attempts + 1
                    val status = if (attempts >= MAX_ATTEMPTS) SuggestionStatus.FAILED else SuggestionStatus.PENDING
                    dao.updateSuggestion(item.copy(status = status.name, attempts = attempts, lastError = error.describe()))
                    SendOutcome.Retry
                } else {
                    dao.updateSuggestion(item.copy(status = SuggestionStatus.FAILED.name, attempts = item.attempts + 1, lastError = error.describe()))
                    SendOutcome.Refused(refusalMessage(error))
                }
            }
        }
    }

    private fun refusalMessage(error: RemoteError): String = when (error) {
        is RemoteError.Rejected ->
            "The dictionary server did not accept this suggestion (error ${error.code})" +
                (error.detail?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "") + ". Please check the text and try again."
        else -> error.describe()
    }

    /** Called at app start: queues the background sender only when something is actually waiting. */
    suspend fun scheduleFlushIfPending() {
        dao.resetInterruptedSuggestions()
        if (dao.suggestionsToSend(1).isNotEmpty()) scheduleFlush()
    }

    fun scheduleFlush() = scheduler.schedule()

    companion object {
        private const val FLUSH_BATCH = 20
        private const val MAX_ATTEMPTS = 8
        private const val FAILED_RETENTION_MS = 30L * 24 * 60 * 60 * 1000
    }
}
