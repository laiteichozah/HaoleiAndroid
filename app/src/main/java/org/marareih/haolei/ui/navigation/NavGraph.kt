package org.marareih.haolei.ui.navigation

import androidx.compose.ui.graphics.Color
import org.marareih.haolei.ui.components.haoleiNavItemColors
import org.marareih.haolei.ui.components.HaoleiNavigationBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import androidx.compose.ui.platform.testTag
import org.marareih.haolei.ui.history.WordOfTheDayHistoryScreen
import org.marareih.haolei.ui.lists.WordListScreen
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.util.Consumer
import android.util.Log
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.marareih.haolei.data.repository.LinkTarget
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.ui.browse.BrowseScreen
import org.marareih.haolei.ui.detail.SuggestImprovementScreen
import org.marareih.haolei.ui.detail.WordDetailScreen
import org.marareih.haolei.ui.favorites.FavoritesScreen
import org.marareih.haolei.ui.history.HistoryScreen
import org.marareih.haolei.ui.learn.LearnScreen
import org.marareih.haolei.ui.progress.ProgressScreen
import org.marareih.haolei.ui.quicklookup.OverlayAccessScreen
import org.marareih.haolei.ui.quicklookup.QuickLookupSettingsScreen
import org.marareih.haolei.ui.search.HomeScreen
import org.marareih.haolei.ui.settings.SettingsScreen

private const val TAG = "NavGraph"

/** Route names in one place. Words are never put in routes: ids are stable, words can contain any character. */
object Routes {
    const val ENTRY = "entry/{id}?lang={lang}"
    const val SUGGEST = "suggest/{entryId}"
    const val PROGRESS = "progress"
    const val HISTORY = "history"
    const val LIST = "list/{id}"
    const val WOTD_HISTORY = "wotd_history"
    const val QUICK_LOOKUP = "quick_lookup"
    const val QUICK_LOOKUP_ACCESS = "quick_lookup_access"

    fun list(id: Long) = "list/$id"

    fun entry(id: Int, lang: DictLang) = "entry/$id?lang=${lang.code}"
    fun suggest(entryId: Int) = "suggest/$entryId"

    /** Routes that must never be restored on the next launch (transient forms). */
    fun isRestorable(route: String) = !route.startsWith("suggest/")
}

sealed class Screen(val route: String, val label: String, val icon: @Composable () -> Unit) {
    data object Home : Screen("home", "Home", { Icon(Icons.Default.Home, null) })
    data object Browse : Screen("browse", "Browse", { Icon(Icons.Default.Book, null) })
    data object Learn : Screen("learn", "Learn", { Icon(Icons.Default.School, null) })
    data object Favorites : Screen("favorites", "Favorites", { Icon(Icons.Default.Favorite, null) })
    data object Settings : Screen("settings", "Settings", { Icon(Icons.Default.Settings, null) })
}

private val TopLevel = listOf(Screen.Home, Screen.Browse, Screen.Learn, Screen.Favorites, Screen.Settings)

private fun NavController.openEntry(id: Int, lang: DictLang) {
    navigate(Routes.entry(id, lang))
}

private fun NavController.switchTo(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Whether to reopen the screen the user was last on. Never when Haolei was opened *by a link* (a widget, a notification, a
 * launcher shortcut, or Quick Lookup's "Open in Haolei"): the link says where to go, and "resume" must not override it.
 */
internal fun shouldRestoreLastRoute(resumeEnabled: Boolean, launchedByLink: Boolean, lastRoute: String?): Boolean =
    resumeEnabled && !launchedByLink && lastRoute != null && !lastRoute.contains("{") && lastRoute != Screen.Home.route

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}

/**
 * Sends a link that arrives while Haolei is already open to the navigation host. Android delivers those through the
 * activity's `onNewIntent`, which a NavController does not watch by itself - without this the app just stays on whatever
 * screen it was on. `NEW_TASK` is removed first: with it, the NavController would restart the whole activity instead of
 * simply navigating.
 */
@Composable
internal fun ForwardNewIntents(navController: NavController, openWebLink: (url: String) -> Unit = {}) {
    val activity = LocalContext.current.findComponentActivity()
    DisposableEffect(navController, activity) {
        val listener = Consumer<Intent> { intent ->
            val web = intent.data
            if (web != null && "https".equals(web.scheme, ignoreCase = true)) {
                // A link from the dictionary website. Never forwarded to the navigation graph as it is, and never logged: it names a word.
                if (intent.action == Intent.ACTION_VIEW) openWebLink(web.toString())
                return@Consumer
            }
            val link = Intent(intent).apply { flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv() }
            val uri = link.data
            runCatching {
                if (uri?.host == "word") {
                    // A word opens *on top of* where the user was, exactly as if they had tapped it in a list: Back returns
                    // there, and each word gets its own screen (a reused screen would keep showing the previous word).
                    navController.navigate(uri)
                } else {
                    // The tabs (search, learn, favorites, Quick Lookup settings) rebuild the stack from their own route.
                    navController.handleDeepLink(link)
                }
            }.onFailure { Log.w(TAG, "Could not open link ${intent.data}: ${it.message}") }
        }
        activity?.addOnNewIntentListener(listener)
        onDispose { activity?.removeOnNewIntentListener(listener) }
    }
}

/**
 * Opens what a link from the dictionary website names, inside the app, and never anywhere else:
 *
 *  * the word is in the local dictionary -> its page, **on top of** the home screen (a cold start) or of where the person was, so Back
 *    returns there and never leaves the app; the same word twice in a row is one screen;
 *  * it is not -> the home screen with the term in the search box: the normal "no results" page and its suggestions. The website is
 *    never opened - that link would bring the person straight back here;
 *  * anything that is not a link to a word -> the home screen.
 *
 * A link that arrives at a cold start waits (briefly) for the navigation graph. Nothing here throws, and the address is not logged.
 */
internal suspend fun openWordLink(
    navController: NavController,
    url: String?,
    resolve: suspend (String?) -> LinkTarget,
    showSearch: (term: String) -> Unit,
) {
    var waits = 0
    while (navController.currentDestination == null && waits++ < GRAPH_WAIT_STEPS) delay(GRAPH_WAIT_MS)
    if (navController.currentDestination == null) return
    val target = try {
        resolve(url)
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (_: Exception) {
        LinkTarget.Home
    }
    runCatching {
        when (target) {
            is LinkTarget.Entry -> navController.navigate(Routes.entry(target.id, target.lang)) { launchSingleTop = true }
            is LinkTarget.NotFound -> {
                showSearch(target.term)
                navController.showHome()
            }
            LinkTarget.Home -> navController.showHome()
        }
    }.onFailure { Log.w(TAG, "Could not open a word link: ${it.javaClass.simpleName}") }
}

/**
 * Back to the home screen, whatever screen the person is on. Not [switchTo]: its `restoreState` would "restore" the very screens it
 * just popped when the current screen was pushed (a word page, a sub-screen) rather than entered as a tab, and nothing would move.
 */
private fun NavController.showHome() {
    if (popBackStack(Screen.Home.route, inclusive = false)) return
    navigate(Screen.Home.route) {
        popUpTo(graph.findStartDestination().id)
        launchSingleTop = true
    }
}

private const val GRAPH_WAIT_MS = 50L
private const val GRAPH_WAIT_STEPS = 100 // 5 seconds

@Composable
fun MainNavigation(
    windowSizeClass: WindowSizeClass,
    preferencesRepository: UserPreferencesRepository,
    /** Drawn above every screen (a dialog, for instance). Gets a way to open Settings > Quick Lookup. */
    overlay: @Composable (openQuickLookupSettings: () -> Unit) -> Unit = {},
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val links: WordLinkViewModel = hiltViewModel()
    val scope = rememberCoroutineScope()
    val openWebLink: (String) -> Unit = remember(navController, links) {
        { url -> scope.launch { openWordLink(navController, url, links::resolve, links::showSearch) } }
    }
    ForwardNewIntents(navController, openWebLink)
    // Opened by a link (widget, notification, shortcut, "Open in Haolei", a word page of the website)? Then do not resume the last
    // screen over it.
    val startIntent = LocalContext.current.findComponentActivity()?.intent
    val launchedByLink = startIntent?.data != null

    // A link from the dictionary website that *started* the app (a cold start). Once only: a rotation, or the system bringing the
    // app back after killing it, must not open the same word again (the saved flag survives both).
    var startLinkHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (startLinkHandled) return@LaunchedEffect
        startLinkHandled = true
        val data = startIntent?.data
        if (data != null && "https".equals(data.scheme, ignoreCase = true) && startIntent?.action == Intent.ACTION_VIEW) {
            openWebLink(data.toString())
        }
    }

    // True once per process (survives rotation) after we had the chance to resume the last screen.
    var isResumed by rememberSaveable { mutableStateOf(false) }
    var isRestoring by remember { mutableStateOf(false) }

    LaunchedEffect(navBackStackEntry, isResumed, isRestoring) {
        if (isResumed && !isRestoring) {
            currentRouteWithArgs(navController)?.let { route ->
                if (Routes.isRestorable(route)) preferencesRepository.updateLastRoute(route)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (isResumed) return@LaunchedEffect
        isRestoring = true
        try {
            val resumeEnabled = preferencesRepository.resumeSessionFlow.first()
            val lastRoute = preferencesRepository.lastRouteFlow.first()
            if (shouldRestoreLastRoute(resumeEnabled, launchedByLink, lastRoute)) {
                while (navController.currentDestination == null) delay(50)
                if (lastRoute != null) {
                    // A stored route can be stale (renamed screen, old app version). Failing to restore must
                    // never stop the app from starting.
                    runCatching {
                        navController.navigate(lastRoute) {
                            popUpTo(Screen.Home.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }.onFailure { Log.w(TAG, "Could not restore '$lastRoute': ${it.message}") }
                }
            }
        } finally {
            isResumed = true
            isRestoring = false
        }
    }

    val navigationType = remember(windowSizeClass) { navigationTypeFor(windowSizeClass.widthSizeClass) }

    AdaptiveNavigationWrapper(navController, navigationType) {
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.fillMaxSize(),
            enterTransition = { fadeIn() + slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start) },
            exitTransition = { fadeOut() + slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End) },
        ) {
            composable(Screen.Home.route, deepLinks = listOf(navDeepLink { uriPattern = "haolei-oss://search" })) {
                HomeScreen(
                    onOpenEntry = { id, _, lang -> navController.openEntry(id, lang) },
                    onNavigateToLearn = { navController.switchTo(Screen.Learn.route) },
                    onNavigateToFavorites = { navController.switchTo(Screen.Favorites.route) },
                    onNavigateToSettings = { navController.switchTo(Screen.Settings.route) },
                    onOpenWordHistory = { navController.navigate(Routes.WOTD_HISTORY) },
                )
            }
            composable(Screen.Browse.route) {
                BrowseScreen(onOpenEntry = { id, _, lang -> navController.openEntry(id, lang) })
            }
            composable(Screen.Learn.route, deepLinks = listOf(navDeepLink { uriPattern = "haolei-oss://learn" })) {
                LearnScreen(onNavigateToProgress = { navController.navigate(Routes.PROGRESS) })
            }
            composable(Routes.PROGRESS) {
                ProgressScreen(onBackClick = { navController.popBackStack() })
            }
            composable(Screen.Favorites.route, deepLinks = listOf(navDeepLink { uriPattern = "haolei-oss://favorites" })) {
                FavoritesScreen(
                    onOpenEntry = { id, _, lang -> navController.openEntry(id, lang) },
                    onOpenList = { id -> navController.navigate(Routes.list(id)) },
                )
            }
            composable(Screen.Settings.route) {
                SettingsScreen(
                    onOpenHistory = { navController.navigate(Routes.HISTORY) },
                    onOpenQuickLookup = { navController.navigate(Routes.QUICK_LOOKUP) },
                )
            }
            composable(Routes.QUICK_LOOKUP, deepLinks = listOf(navDeepLink { uriPattern = "haolei-oss://quicklookup" })) {
                QuickLookupSettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAccess = { navController.navigate(Routes.QUICK_LOOKUP_ACCESS) },
                )
            }
            composable(Routes.QUICK_LOOKUP_ACCESS) {
                OverlayAccessScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = Routes.LIST,
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) {
                WordListScreen(
                    onBack = { navController.popBackStack() },
                    onOpenEntry = { id, _, lang -> navController.openEntry(id, lang) },
                )
            }
            composable(Routes.WOTD_HISTORY) {
                WordOfTheDayHistoryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenEntry = { id, _, lang -> navController.openEntry(id, lang) },
                )
            }
            composable(Routes.HISTORY) {
                HistoryScreen(
                    onBack = { navController.popBackStack() },
                    onSearch = { navController.switchTo(Screen.Home.route) },
                )
            }
            composable(
                route = Routes.ENTRY,
                arguments = listOf(
                    navArgument("id") { type = NavType.IntType },
                    navArgument("lang") { type = NavType.StringType; defaultValue = DictLang.EN.code },
                ),
                // Widgets, notifications and shared links open a word directly: haolei-oss://word/42
                deepLinks = listOf(navDeepLink { uriPattern = "haolei-oss://word/{id}?lang={lang}" }),
            ) {
                WordDetailScreen(
                    onBackClick = { navController.popBackStack() },
                    onSuggestImprovementClick = { id -> navController.navigate(Routes.suggest(id)) },
                    onOpenRelated = { id, _, lang -> navController.openEntry(id, lang) },
                )
            }
            composable(
                route = Routes.SUGGEST,
                arguments = listOf(navArgument("entryId") { type = NavType.IntType }),
            ) {
                SuggestImprovementScreen(onBackClick = { navController.popBackStack() })
            }
        }
    }
    overlay { navController.navigate(Routes.QUICK_LOOKUP) }
}

/** The current route with its placeholders filled in, e.g. `entry/42?lang=en`. */
private fun currentRouteWithArgs(navController: NavController): String? {
    val entry = navController.currentBackStackEntry ?: return null
    var route = entry.destination.route ?: return null
    entry.arguments?.let { bundle ->
        for (key in bundle.keySet()) {
            val value = bundle.get(key)?.toString().orEmpty()
            if (value.isNotEmpty() && route.contains("{$key}")) route = route.replace("{$key}", Uri.encode(value))
        }
    }
    return route
}

enum class NavigationType { BOTTOM_NAVIGATION, NAVIGATION_RAIL, PERMANENT_DRAWER }

/** Phones get a bottom bar, small tablets and unfolded foldables a rail, large tablets a permanent drawer. */
internal fun navigationTypeFor(width: WindowWidthSizeClass): NavigationType = when (width) {
    WindowWidthSizeClass.Expanded -> NavigationType.PERMANENT_DRAWER
    WindowWidthSizeClass.Medium -> NavigationType.NAVIGATION_RAIL
    else -> NavigationType.BOTTOM_NAVIGATION
}

@Composable
fun AdaptiveNavigationWrapper(
    navController: NavHostController,
    navigationType: NavigationType,
    content: @Composable () -> Unit,
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    fun isSelected(screen: Screen) = destination?.hierarchy?.any { it.route == screen.route } == true
    val onTopLevelScreen = TopLevel.any(::isSelected) || destination == null

    Row(modifier = Modifier.fillMaxSize()) {
        when (navigationType) {
            NavigationType.PERMANENT_DRAWER -> {
                PermanentNavigationDrawer(
                    drawerContent = {
                        PermanentDrawerSheet(modifier = Modifier.width(240.dp), drawerContainerColor = Color.Transparent) {
                            Spacer(Modifier.height(16.dp))
                            Text("Haolei", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                            TopLevel.forEach { screen ->
                                NavigationDrawerItem(
                                    label = { Text(screen.label) },
                                    selected = isSelected(screen),
                                    onClick = { navController.switchTo(screen.route) },
                                    icon = screen.icon,
                                    colors = androidx.compose.material3.NavigationDrawerItemDefaults.colors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        unselectedContainerColor = Color.Transparent,
                                    ),
                                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).testTag("nav-${screen.route}"),
                                )
                            }
                        }
                    },
                ) {
                    Box(modifier = Modifier.fillMaxSize()) { content() }
                }
                return@Row
            }
            NavigationType.NAVIGATION_RAIL -> NavigationRail(containerColor = Color.Transparent) {
                Spacer(Modifier.weight(1f))
                TopLevel.forEach { screen ->
                    NavigationRailItem(
                        selected = isSelected(screen),
                        onClick = { navController.switchTo(screen.route) },
                        icon = screen.icon,
                        label = { Text(screen.label) },
                        colors = androidx.compose.material3.NavigationRailItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.testTag("nav-${screen.route}"),
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            NavigationType.BOTTOM_NAVIGATION -> Unit
        }

        HaoleiScaffold(
            modifier = Modifier.weight(1f),
            bottomBar = {
                if (navigationType == NavigationType.BOTTOM_NAVIGATION && onTopLevelScreen) {
                    HaoleiNavigationBar {
                        TopLevel.forEach { screen ->
                            val selected = isSelected(screen)
                            NavigationBarItem(
                                icon = screen.icon,
                                label = { Text(screen.label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                                selected = selected,
                                onClick = { navController.switchTo(screen.route) },
                                colors = haoleiNavItemColors(),
                                modifier = Modifier.testTag("nav-${screen.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) { content() }
        }
    }
}
