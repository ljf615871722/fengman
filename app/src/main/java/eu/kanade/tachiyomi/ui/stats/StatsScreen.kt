package eu.kanade.tachiyomi.ui.stats

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.hazeSource
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.stats.StatsScreenContent
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.tachiyomi.ui.home.rememberGlassHazeState
import mihon.core.navigation.LocalNavigator
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

@Composable
fun StatsScreen() {
    val navigator = LocalNavigator.current

    val viewModel = metroViewModel<StatsViewModel>()
    val state by viewModel.state.collectAsState()

    // Fork V3.9: shared Haze state — content is the blur source, the glass
    // top bar samples it. Same recipe as the floating dock, API 31+ only.
    val glassHazeState = rememberGlassHazeState()

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(MR.strings.label_stats),
                navigateUp = navigator::pop,
                scrollBehavior = scrollBehavior,
                hazeState = glassHazeState,
            )
        },
    ) { paddingValues ->
        if (state is StatsScreenState.Loading) {
            LoadingScreen()
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(glassHazeState),
        ) {
            StatsScreenContent(
                state = state as StatsScreenState.Success,
                paddingValues = paddingValues,
            )
        }
    }
}
