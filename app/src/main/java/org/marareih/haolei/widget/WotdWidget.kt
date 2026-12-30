package org.marareih.haolei.widget

import org.marareih.haolei.R
import androidx.glance.color.ColorProvider
import androidx.glance.ImageProvider
import androidx.compose.ui.graphics.Color
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import org.marareih.haolei.MainActivity
import org.marareih.haolei.data.repository.DictionaryRepository
import org.marareih.haolei.data.repository.WordOfTheDayRepository

/**
 * Home-screen "Word of the Day".
 *
 * Draws the word the dictionary server chose for today's UTC date, from the answer the phone saved ([WordOfTheDayRepository]) - so it
 * works in airplane mode and always matches the Home card. It never picks a word itself: with nothing saved for today it shows a
 * neutral prompt. Nothing is fetched here: [WidgetRefreshWorker] and the app ask the server and then repaint the widget. Colors come
 * from [GlanceTheme] (Material You on Android 12+, Material 3 defaults below), so it follows light/dark mode instead of being
 * hard-coded white.
 */
/**
 * Widget colours. The background is a drawable (a gradient with a fine edge) that has a light and a dark variant, so
 * these text colours are fixed pairs for the two: dark ink on the pale gradient, light ink on the deep one.
 */
private val PrimaryText = ColorProvider(day = Color(0xFF14172A), night = Color(0xFFECEEFC))
private val AccentText = ColorProvider(day = Color(0xFF3A40B8), night = Color(0xFFA5ADFF))
private val WarmText = ColorProvider(day = Color(0xFF8A5A00), night = Color(0xFFF2C14E))

class WotdWidget : GlanceAppWidget() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WotdWidgetEntryPoint {
        fun dictionaryRepository(): DictionaryRepository
        fun wordOfTheDayRepository(): WordOfTheDayRepository
    }

    private data class WidgetWord(val id: Int, val english: String, val mara: String, val pos: String?)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = EntryPointAccessors.fromApplication(context.applicationContext, WotdWidgetEntryPoint::class.java)
        val word = try {
            entryPoint.wordOfTheDayRepository().current()?.let { WidgetWord(it.id, it.englishWord, it.maraWord, it.partOfSpeech) }
        } catch (_: Exception) {
            null // the saved file is briefly unreadable; show the empty state instead of crashing the widget
        }
        // A word the server chose may not be in this phone's dictionary yet: then a tap opens the app instead of "Word not found".
        val onThisPhone = word != null && try {
            entryPoint.dictionaryRepository().getEntry(word.id) != null
        } catch (_: Exception) {
            false
        }
        val open = if (word != null && onThisPhone) {
            actionStartActivity(Intent(Intent.ACTION_VIEW, Uri.parse("haolei-oss://word/${word.id}")).setPackage(context.packageName))
        } else {
            actionStartActivity(Intent(context, MainActivity::class.java))
        }

        provideContent {
            GlanceTheme { Content(word, open) }
        }
    }

    @Composable
    private fun Content(word: WidgetWord?, open: androidx.glance.action.Action) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ImageProvider(R.drawable.widget_background))
                .cornerRadius(24.dp)
                .padding(18.dp)
                .clickable(open),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = "WORD OF THE DAY",
                style = TextStyle(color = AccentText, fontSize = 11.sp, fontWeight = FontWeight.Bold),
            )
            Spacer(GlanceModifier.height(6.dp))
            if (word == null) {
                Text(
                    text = "Open Haolei to see today's word",
                    style = TextStyle(color = PrimaryText, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                )
            } else {
                Text(
                    text = word.english,
                    style = TextStyle(color = PrimaryText, fontSize = 24.sp, fontWeight = FontWeight.Bold),
                    maxLines = 2,
                )
                Text(
                    text = word.mara,
                    style = TextStyle(color = AccentText, fontSize = 17.sp, fontWeight = FontWeight.Medium),
                    maxLines = 2,
                )
                word.pos?.let {
                    Spacer(GlanceModifier.height(4.dp))
                    Text(text = it.lowercase(), style = TextStyle(color = WarmText, fontSize = 12.sp))
                }
            }
        }
    }
}
