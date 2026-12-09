package eu.kanade.tachiyomi.ui.deeplink

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import mihon.core.navigation.GlobalSearchRoute
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen

@Composable
fun DeepLinkScreen(query: String) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current

    val viewModel = assistedMetroViewModel<DeepLinkViewModel, DeepLinkViewModel.Factory> { create(query = query) }
    val state by viewModel.state.collectAsState()
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(MR.strings.action_search_hint),
                navigateUp = navigator::pop,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { contentPadding ->
        LoadingScreen(Modifier.padding(contentPadding))
    }

    // 只处理一次：回退到本屏时 LaunchedEffect 会重跑，不加守卫会再次 push，
    // 用户就经本屏退不回 Home（返回键循环）。rememberSaveable 让守卫随本 entry
    // 的返回栈一起保存、重组也不丢；旧版 Voyager 写法同样有此问题，不是 Nav3 新引入的。
    var handled by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state) {
        if (handled) return@LaunchedEffect
        when (val result = state) {
            is DeepLinkViewModel.State.Loading -> Unit
            is DeepLinkViewModel.State.NoResults -> {
                // 返回栈一致性：改为 push，保留 Deeplink 入口在栈中（上游用 replace）。
                handled = true
                navigator.push(GlobalSearchRoute(query))
            }
            is DeepLinkViewModel.State.Result -> {
                handled = true
                if (result.chapterId == null) {
                    // 返回栈一致性：改为 push（上游用 replace）
                    navigator.push(MangaRoute(result.manga.id, true))
                } else {
                    navigator.pop()
                    ReaderActivity.newIntent(context, result.manga.id, result.chapterId)
                        .also(context::startActivity)
                }
            }
        }
    }
}
