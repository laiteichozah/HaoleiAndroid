package org.marareih.haolei

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.marareih.haolei.quicklookup.ClipboardLookupManager
import org.marareih.haolei.quicklookup.QuickLookupActivity
import org.marareih.haolei.ui.common.SearchLauncher
import org.marareih.haolei.ui.quicklookup.ClipboardOfferBanner
import org.marareih.haolei.ui.quicklookup.QuickLookupIntro
import org.marareih.haolei.data.repository.ThemeMode
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.ui.detail.TtsManager
import org.marareih.haolei.ui.navigation.MainNavigation
import org.marareih.haolei.ui.theme.HaoleiTheme
import org.marareih.haolei.ui.theme.ThemeViewModel
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val themeViewModel: ThemeViewModel by viewModels()

    @Inject lateinit var preferencesRepository: UserPreferencesRepository
    @Inject lateinit var tts: TtsManager
    @Inject lateinit var clipboardLookup: ClipboardLookupManager
    @Inject lateinit var searchLauncher: SearchLauncher

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleSearchExtra(intent)
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val currentTheme by themeViewModel.theme.collectAsStateWithLifecycle()
            val themeMode by themeViewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicColor by themeViewModel.dynamicColor.collectAsStateWithLifecycle()
            val density by themeViewModel.density.collectAsStateWithLifecycle()
            val fontSize by themeViewModel.fontSize.collectAsStateWithLifecycle()
            val lineSpacing by themeViewModel.lineSpacing.collectAsStateWithLifecycle()
            val reduceMotionPref by themeViewModel.reduceMotion.collectAsStateWithLifecycle()
            // Respect the system "remove animations" switch as well as Haolei's own setting.
            val systemMotionOff = remember { Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }

            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            HaoleiTheme(
                darkTheme = darkTheme,
                dynamicColor = dynamicColor,
                appTheme = currentTheme,
                density = density,
                fontSize = fontSize,
                lineSpacing = lineSpacing,
                reduceMotion = reduceMotionPref || systemMotionOff,
            ) {
                val offer by clipboardLookup.offer.collectAsStateWithLifecycle()
                // Opened by a link (a notification, a widget, a shortcut)? That person came for a particular word: no questions.
                val launchedByLink = remember { intent?.data != null }
                Box(Modifier.fillMaxSize()) {
                    MainNavigation(
                        windowSizeClass, preferencesRepository,
                        // Most people never find Quick Lookup in Settings, so while it is off Haolei offers it, once per launch.
                        overlay = { openSettings -> QuickLookupIntro(launchedByLink = launchedByLink, onOpenSettings = openSettings) },
                    )
                    // Only ever shown in Quick Lookup's "offer to look it up" mode, for a newly copied word.
                    ClipboardOfferBanner(
                        offer = offer,
                        onLookup = { text ->
                            clipboardLookup.clearOffer()
                            startActivity(QuickLookupActivity.textIntent(this@MainActivity, text))
                        },
                        onDismiss = clipboardLookup::clearOffer,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSearchExtra(intent)
    }

    /** A Quick Lookup popup's "Search in Haolei" sends the text it could not find; Home puts it in the search box. */
    private fun handleSearchExtra(intent: Intent?) {
        val query = intent?.getStringExtra(EXTRA_SEARCH_QUERY)?.takeIf { it.isNotBlank() } ?: return
        intent.removeExtra(EXTRA_SEARCH_QUERY)
        searchLauncher.open(query)
    }

    /**
     * Quick Lookup's "when I open Haolei" setting. Android lets an app read the clipboard only while one of its windows has
     * focus, and this is such a moment. A no-op unless the user turned that setting on; see [ClipboardLookupManager].
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        lifecycleScope.launch {
            clipboardLookup.onHaoleiFocused()?.let { text ->
                startActivity(QuickLookupActivity.textIntent(this@MainActivity, text))
            }
        }
    }

    override fun onDestroy() {
        // Frees the text-to-speech service connection; it is recreated lazily on the next use.
        if (isFinishing) tts.release()
        super.onDestroy()
    }

    companion object {
        /** Extra on a `haolei-oss://search` intent: text to put in Home's search box. */
        const val EXTRA_SEARCH_QUERY = "org.marareih.haolei.extra.SEARCH_QUERY"
    }
}
