package eu.kanade.tachiyomi.ui.browse.extension

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.ExtensionScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoresScreen
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.ui.browse.extension.details.ExtensionDetailsScreen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun extensionsTab(
    extensionsViewModel: ExtensionsViewModel,
): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current

    val updatesCount by extensionsViewModel.updatesCount.collectAsStateWithLifecycle()
    var privateExtensionToUninstall by remember { mutableStateOf<Extension.Installed?>(null) }
    // Fork: Quick setup dialog state.
    val quickSetupState by extensionsViewModel.quickSetupState.collectAsStateWithLifecycle()
    var quickSetupStoreUrl by remember { mutableStateOf("") }

    return TabContent(
        titleRes = MR.strings.label_extensions,
        badgeNumber = updatesCount.takeIf { it > 0 },
        searchEnabled = true,
        actions = listOf(
            AppBar.OverflowAction(
                title = stringResource(MR.strings.action_filter),
                onClick = { navigator.push(ExtensionFilterScreen()) },
            ),
            AppBar.OverflowAction(
                title = stringResource(MR.strings.extensionStores),
                onClick = { navigator.push(ExtensionStoresScreen()) },
            ),
            // Fork: one-tap install of the E-Hentai source extension.
            AppBar.OverflowAction(
                title = "Quick setup",
                onClick = { extensionsViewModel.runQuickSetup() },
            ),
        ),
        content = { contentPadding, _ ->
            val state by extensionsViewModel.state.collectAsStateWithLifecycle()

            BackHandler(enabled = state.searchQuery != null) {
                extensionsViewModel.search(null)
            }

            ExtensionScreen(
                state = state,
                contentPadding = contentPadding,
                searchQuery = state.searchQuery,
                onLongClickItem = { extension ->
                    when (extension) {
                        is Extension.Available -> extensionsViewModel.installExtension(extension)
                        is Extension.Installed -> {
                            if (context.isPackageInstalled(extension.pkgName)) {
                                extensionsViewModel.uninstallExtension(extension)
                            } else {
                                privateExtensionToUninstall = extension
                            }
                        }
                    }
                },
                onClickItemCancel = extensionsViewModel::cancelInstallUpdateExtension,
                onClickUpdateAll = extensionsViewModel::updateAllExtensions,
                onOpenWebView = { extension ->
                    extension.sources.getOrNull(0)?.let {
                        navigator.push(
                            WebViewScreen(
                                url = it.baseUrl,
                                initialTitle = it.name,
                                sourceId = it.id,
                            ),
                        )
                    }
                },
                onInstallExtension = extensionsViewModel::installExtension,
                onOpenExtension = { navigator.push(ExtensionDetailsScreen(it.pkgName)) },
                onTrustExtension = { extensionsViewModel.trustExtension(it) },
                onUninstallExtension = { extensionsViewModel.uninstallExtension(it) },
                onUpdateExtension = extensionsViewModel::updateExtension,
                onRefresh = extensionsViewModel::findAvailableExtensions,
            )

            privateExtensionToUninstall?.let { extension ->
                ExtensionUninstallConfirmation(
                    extensionName = extension.name,
                    onClickConfirm = {
                        extensionsViewModel.uninstallExtension(extension)
                    },
                    onDismissRequest = {
                        privateExtensionToUninstall = null
                    },
                )
            }

            // Fork: Quick setup progress / result dialog.
            when (val quickSetup = quickSetupState) {
                is ExtensionsViewModel.QuickSetupState.Idle -> {}
                else -> {
                    QuickSetupDialog(
                        state = quickSetup,
                        storeUrl = quickSetupStoreUrl,
                        onStoreUrlChange = { quickSetupStoreUrl = it },
                        onAddStore = {
                            extensionsViewModel.addQuickSetupStore(quickSetupStoreUrl)
                        },
                        onDismissRequest = { extensionsViewModel.dismissQuickSetup() },
                    )
                }
            }
        },
    )
}

@Composable
private fun QuickSetupDialog(
    state: ExtensionsViewModel.QuickSetupState,
    storeUrl: String,
    onStoreUrlChange: (String) -> Unit,
    onAddStore: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    // Plain-text labels on purpose — this fork adds no new i18n strings.
    val (title, body) = when (state) {
        is ExtensionsViewModel.QuickSetupState.Refreshing ->
            "Quick setup" to "Refreshing the extension stores…"
        is ExtensionsViewModel.QuickSetupState.Installing ->
            "Quick setup" to "Installing ${state.currentName} (${state.done + 1} of ${state.total})…"
        is ExtensionsViewModel.QuickSetupState.Done -> {
            val installed = state.installed.joinToString("\n").ifEmpty { "Nothing installed." }
            val failed = state.failed.joinToString("\n").takeIf { it.isNotEmpty() }
                ?.let { "\n\nFailed:\n$it" }.orEmpty()
            "Quick setup done" to "$installed$failed"
        }
        is ExtensionsViewModel.QuickSetupState.NeedsStore -> {
            val error = state.error?.let { "\n\nCould not add that store: $it" }.orEmpty()
            "Quick setup" to
                "No added extension store lists the E-Hentai extension. " +
                "Paste your E-Hentai extension repo URL once below " +
                "(the repo.json / index URL you already use in Extension Stores) " +
                "and setup will retry.$error"
        }
        is ExtensionsViewModel.QuickSetupState.Idle -> "" to ""
    }
    AlertDialog(
        title = { Text(text = title) },
        text = {
            Column {
                Text(text = body)
                if (state is ExtensionsViewModel.QuickSetupState.NeedsStore) {
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = storeUrl,
                        onValueChange = onStoreUrlChange,
                        label = { Text(text = "Extension repo URL") },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            if (state is ExtensionsViewModel.QuickSetupState.NeedsStore) {
                TextButton(
                    enabled = storeUrl.isNotBlank(),
                    onClick = onAddStore,
                ) {
                    Text(text = "Add store & retry")
                }
            } else {
                TextButton(onClick = onDismissRequest) {
                    Text(text = stringResource(MR.strings.action_ok))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
        onDismissRequest = onDismissRequest,
    )
}

@Composable
private fun ExtensionUninstallConfirmation(
    extensionName: String,
    onClickConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        title = {
            Text(text = stringResource(MR.strings.ext_confirm_remove))
        },
        text = {
            Text(text = stringResource(MR.strings.remove_private_extension_message, extensionName))
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onClickConfirm()
                    onDismissRequest()
                },
            ) {
                Text(text = stringResource(MR.strings.ext_remove))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
        onDismissRequest = onDismissRequest,
    )
}
