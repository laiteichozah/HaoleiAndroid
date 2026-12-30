package org.marareih.haolei.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DensityMedium
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.repository.LayoutDensity
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.ui.theme.HaoleiTheme
import org.robolectric.annotation.Config

/** The Settings choice chips: every label stays on one line inside its chip, whatever the phone or the font size. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h640dp")
class ChipRowTest {
    @get:Rule val compose = createComposeRule()

    private fun show(fontScale: Float, density: LayoutDensity = LayoutDensity.COMFORTABLE) = compose.setContent {
        val base = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
            HaoleiTheme(dynamicColor = false) {
                Column {
                    ChoiceRow("List density", Icons.Default.DensityMedium, LayoutDensity.entries, density, { it.label }, {})
                    ChoiceRow(
                        "Default search direction", Icons.Default.SwapHoriz, SearchDirection.entries, SearchDirection.MRH_EN,
                        { if (it == SearchDirection.EN_MRH) "English → Mara" else "Mara → English" }, {},
                    )
                }
            }
        }
    }

    /**
     * The chips of one row must all be exactly as tall as each other. A label that broke into two lines (the bug: "Comfortabl" /
     * "e") makes its chip taller than its neighbours, and a chip pushed to a second line keeps the same height.
     */
    private fun assertWhole(labels: List<String>, what: String) {
        val heights = labels.map {
            compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot().height.value
        }
        assertTrue("$what chips differ in height $heights: a label has wrapped", heights.max() - heights.min() <= 1f)
    }

    private val density get() = LayoutDensity.entries.map { it.label }
    private val direction = listOf("English → Mara", "Mara → English")

    @Test fun `the density labels are short`() {
        assertEquals(listOf("Compact", "Default", "Spacious"), LayoutDensity.entries.map { it.label })
        assertTrue(LayoutDensity.entries.all { it.label.length <= 8 })
    }

    @Test fun `every density chip is one line with the longest one selected`() {
        show(1f)
        assertWhole(density, "density")
        compose.onNodeWithText("Comfortable").assertDoesNotExist()
    }

    @Test fun `the English-Mara direction chips are one line each`() {
        show(1f)
        assertWhole(direction, "direction")
    }

    @Test fun `at a large system font the chips move to a second line but stay whole`() {
        show(1.6f)
        assertWhole(density, "density")
        assertWhole(direction, "direction")
    }

    @Test fun `at the largest system font nothing is cut off`() {
        show(2f)
        assertWhole(density, "density")
        assertWhole(direction, "direction")
    }
}
