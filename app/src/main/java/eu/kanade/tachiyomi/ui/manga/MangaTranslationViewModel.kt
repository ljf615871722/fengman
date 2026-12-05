package eu.kanade.tachiyomi.ui.manga

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.data.translation.LocalTranslator
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga

/**
 * P2: 详情页本地翻译的状态机。翻译本身在 LocalTranslator（ML Kit 离线模型 +
 * 数据库缓存）；这里只管总开关、可用性（Play 服务在不在）和 UI 状态。
 * 翻译是用户点了“翻译”才触发的，绝不在打开详情页 / 启动时自动翻。
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class MangaTranslationViewModel(
    private val localTranslator: LocalTranslator,
    private val libraryPreferences: LibraryPreferences,
) : ViewModel() {

    /** 详情页翻译的 UI 状态（presentation 层直接读）。 */
    data class UiState(
        /** 总开关开着且手机有 Play 服务——否则翻译入口直接隐藏，不报错。 */
        val available: Boolean = false,
        val status: Status = Status.Idle,
        val translatedTitle: String? = null,
        val translatedDescription: String? = null,
        val translatedTags: List<String>? = null,
        /** 翻完后默认显示译文；用户可切回原文。 */
        val showTranslated: Boolean = true,
        /** 有字段因没 Wi-Fi 下不了模型时，界面同时提示“需 Wi-Fi”。 */
        val needsWifi: Boolean = false,
    ) {
        enum class Status {
            Idle,
            Downloading,
            Translating,
            Translated,
            NeedWifi,
            Error,
        }
    }

    private val _state = MutableStateFlow(
        UiState(
            available = libraryPreferences.localTranslationEnabled.get() &&
                localTranslator.isPlayServicesAvailable(),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // 总开关在设置页改了，详情页的翻译入口跟着现/藏。
            libraryPreferences.localTranslationEnabled.changes().collect { enabled ->
                _state.update {
                    it.copy(available = enabled && localTranslator.isPlayServicesAvailable())
                }
            }
        }
    }

    /** 用户点了“翻译”：标题/简介/标签各翻各的（缓存优先），只翻当前这本。 */
    fun translate(manga: Manga) {
        val current = _state.value
        if (current.status == UiState.Status.Downloading || current.status == UiState.Status.Translating) return
        viewModelScope.launch {
            _state.update { it.copy(status = UiState.Status.Translating, needsWifi = false) }
            // Task 被取消（或协程被取消）时别卡在 Translating：状态回 Idle，用户能再点；
            // 取消异常照常往上抛，不吞。
            val translated = try {
                localTranslator.translateManga(manga) { phase ->
                    _state.update { state ->
                        when (phase) {
                            LocalTranslator.Phase.DownloadingModel -> state.copy(status = UiState.Status.Downloading)
                            LocalTranslator.Phase.Translating -> state.copy(status = UiState.Status.Translating)
                        }
                    }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(status = UiState.Status.Idle) }
                throw e
            }
            _state.update { state ->
                when {
                    // 三个字段全是“不用翻”（空白/纯数字/测不出语言）：保持原状，不报失败。
                    !translated.attempted -> state.copy(status = UiState.Status.Idle)
                    translated.title == null && translated.description == null &&
                        translated.tags == null && translated.needsWifi ->
                        state.copy(status = UiState.Status.NeedWifi, needsWifi = true)
                    translated.title == null && translated.description == null &&
                        translated.tags == null ->
                        state.copy(status = UiState.Status.Error)
                    else -> state.copy(
                        status = UiState.Status.Translated,
                        translatedTitle = translated.title,
                        translatedDescription = translated.description,
                        translatedTags = translated.tags,
                        showTranslated = true,
                        needsWifi = translated.needsWifi,
                    )
                }
            }
        }
    }

    /** 译文/原文切换（只在翻完后显示）。 */
    fun toggleShowTranslated() {
        _state.update { it.copy(showTranslated = !it.showTranslated) }
    }
}
