package eu.kanade.presentation.more.settings

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.hazeSource
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.ui.home.rememberGlassHazeState
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun PreferenceScaffold(
    titleRes: StringResource,
    actions: @Composable RowScope.() -> Unit = {},
    onBackPressed: (() -> Unit)? = null,
    itemsProvider: @Composable () -> List<Preference>,
) {
    // Fork V4.7: each settings sub-page owns its HazeState — the preference
    // list below is the blur source and the AppBar above it goes glass.
    // One change here covers all sub-pages (they all go through this scaffold).
    val hazeState = rememberGlassHazeState()
    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(titleRes),
                navigateUp = onBackPressed,
                actions = actions,
                scrollBehavior = it,
                hazeState = hazeState,
            )
        },
        content = { contentPadding ->
            PreferenceScreen(
                items = itemsProvider(),
                modifier = Modifier.hazeSource(hazeState),
                contentPadding = contentPadding,
            )
        },
    )
}
