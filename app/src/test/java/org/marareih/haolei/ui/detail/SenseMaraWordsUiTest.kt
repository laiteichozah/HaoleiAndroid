package org.marareih.haolei.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.ui.theme.HaoleiTheme

/** The word page shows the Mara words of every sense under its definition, like the website. */
@RunWith(AndroidJUnit4::class)
class SenseMaraWordsUiTest {
    @get:Rule val compose = createComposeRule()

    private val past = EntryWithMeanings(
        entry(1, "past", "pai haw, lei haw, khô haw", pos = "adjective"),
        listOf(
            meaning(10, 1, "elapsed", maraWords = """["pai haw","lei haw","khô haw"]"""),
            meaning(11, 1, "of earlier time", maraWords = """["hlâno"]"""),
            meaning(12, 1, "onetime", maraWords = """["eikha nota"]"""),
            meaning(13, 1, "expressing action that took place previously", maraWords = """["hnôhlâ"]"""),
        ),
    )

    private fun show(entry: EntryWithMeanings, lang: DictLang = DictLang.EN) {
        compose.setContent {
            HaoleiTheme(dynamicColor = false) {
                // tall enough for the lazy list to compose every sense at once (they are below the screen, so the checks are "exists")
                Box(Modifier.requiredHeight(6000.dp)) {
                    LazyColumn { entrySection(entry, lang, null, SpeechSupport(true, false), { _, _ -> }, {}) }
                }
            }
        }
    }

    @Test fun `each sense shows a Mara label and its own Mara words`() {
        show(past)
        compose.onAllNodesWithText("MARA").assertCountEquals(4)
        compose.onNodeWithText("pai haw  ·  lei haw  ·  khô haw").assertExists()
        compose.onNodeWithText("hlâno").assertExists()
        compose.onNodeWithText("eikha nota").assertExists()
        compose.onNodeWithText("hnôhlâ").assertExists()
    }

    @Test fun `the definitions are still there`() {
        show(past)
        compose.onNodeWithText("elapsed").assertExists()
        compose.onNodeWithText("expressing action that took place previously").assertExists()
    }

    @Test fun `the Mara to English direction shows them too`() {
        show(past, DictLang.MRH)
        compose.onAllNodesWithText("MARA").assertCountEquals(4)
        compose.onNodeWithText("hnôhlâ").assertExists()
    }

    @Test fun `a word with one sense that only repeats its headline has no Mara line`() {
        show(EntryWithMeanings(entry(2, "water", "ti"), listOf(meaning(20, 2, "Clear liquid to drink.", maraWords = """["ti"]"""))))
        compose.onAllNodesWithText("MARA").assertCountEquals(0)
        compose.onNodeWithText("Clear liquid to drink.").assertExists()
    }

    @Test fun `a word with one sense shows the Mara words its headline leaves out`() {
        show(EntryWithMeanings(entry(3, "go", "sie, chakâ, charei"), listOf(meaning(30, 3, "depart", maraWords = """["sie","chakâ","charei","âdi"]"""))))
        compose.onAllNodesWithText("MARA").assertCountEquals(1)
        compose.onNodeWithText("sie  ·  chakâ  ·  charei  ·  âdi").assertExists()
    }

    @Test fun `senses that carry no Mara words show no label`() {
        show(EntryWithMeanings(entry(4, "one", "kha"), listOf(meaning(40, 4, "the number 1"), meaning(41, 4, "a single thing"))))
        compose.onAllNodesWithText("MARA").assertCountEquals(0)
    }
}
