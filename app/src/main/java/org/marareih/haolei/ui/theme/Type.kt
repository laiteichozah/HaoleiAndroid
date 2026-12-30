package org.marareih.haolei.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.marareih.haolei.R

/**
 * Haolei's two typefaces, both under the SIL Open Font License (see docs/licenses) and bundled as variable fonts
 * subset to the Latin ranges the app needs, including the combining marks and the accented letters Mara uses (ô, â...).
 *
 *  * **Newsreader**, a serif drawn for reading on screens, for headwords, titles and anything that should feel like a page
 *    of a dictionary;
 *  * **Inter**, a neutral humanist sans, for the interface: labels, buttons, body text and numbers.
 */
@OptIn(ExperimentalTextApi::class)
private fun serif(weight: Int, italic: Boolean = false) = Font(
    resId = if (italic) R.font.newsreader_italic_var else R.font.newsreader_var,
    weight = FontWeight(weight),
    style = if (italic) FontStyle.Italic else FontStyle.Normal,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

@OptIn(ExperimentalTextApi::class)
private fun sans(weight: Int) = Font(
    resId = R.font.inter_var,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val HaoleiSerif = FontFamily(
    serif(400), serif(500), serif(600), serif(700),
    serif(400, italic = true), serif(500, italic = true), serif(600, italic = true),
)

val HaoleiSans = FontFamily(sans(400), sans(500), sans(600), sans(700))

val Typography = Typography(
    // Display and headline: the dictionary's voice.
    displayLarge = TextStyle(fontFamily = HaoleiSerif, fontWeight = FontWeight.Medium, fontSize = 52.sp, lineHeight = 58.sp, letterSpacing = (-0.5).sp),
    displayMedium = TextStyle(fontFamily = HaoleiSerif, fontWeight = FontWeight.Medium, fontSize = 44.sp, lineHeight = 50.sp, letterSpacing = (-0.4).sp),
    displaySmall = TextStyle(fontFamily = HaoleiSerif, fontWeight = FontWeight.SemiBold, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.3).sp),
    headlineLarge = TextStyle(fontFamily = HaoleiSerif, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.2).sp),
    headlineMedium = TextStyle(fontFamily = HaoleiSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.1).sp),
    headlineSmall = TextStyle(fontFamily = HaoleiSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = 0.sp),
    titleLarge = TextStyle(fontFamily = HaoleiSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 0.sp),

    // Titles, body and labels: the interface.
    titleMedium = TextStyle(fontFamily = HaoleiSans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontFamily = HaoleiSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = HaoleiSans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 25.sp, letterSpacing = 0.1.sp),
    bodyMedium = TextStyle(fontFamily = HaoleiSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.1.sp),
    bodySmall = TextStyle(fontFamily = HaoleiSans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.2.sp),
    labelLarge = TextStyle(fontFamily = HaoleiSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = HaoleiSans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontFamily = HaoleiSans, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp),
)
