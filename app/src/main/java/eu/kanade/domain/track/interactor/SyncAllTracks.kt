package eu.kanade.domain.track.interactor

import android.content.Context
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.track.TrackerManager
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.track.interactor.GetTracks

/**
 * 追踪双向同步：批量遍历 manga，组合现有的单本 interactor，不重写其同步逻辑。
 *
 * 默认 [invoke] 的 bidirectional = false，保持既有策略：
 *   - 远端→本地：SyncChapterProgressWithTrack 只同步 EnhancedTracker，且 lastRead 取 max(remote, local)，只增不回退；
 *   - 本地→远端：TrackChapter 按本地最大已读章节推送。
 *
 * bidirectional = true 时额外调用 RefreshTracks 强制远端刷新覆盖本地。注意：RefreshTracks 内部
 * 是 refresh → upsert → syncChapterProgressWithTrack → tracker.update 的回写链路，与本类后续的
 * TrackChapter 叠加存在循环回写风险（进度抖动 / 重复更新）。建议仅在周期任务或 Wi-Fi 下按需触发，
 * 避免逐章实时调用，并对失败采用退避重试与节流。
 */
@Inject
class SyncAllTracks(
    private val context: Context,
    private val getTracks: GetTracks,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val trackerManager: TrackerManager,
    private val syncChapterProgressWithTrack: SyncChapterProgressWithTrack,
    private val trackChapter: TrackChapter,
    private val refreshTracks: RefreshTracks,
) {

    data class Result(
        /** 成功处理的 manga 数量。 */
        val updatedCount: Int,
        /** 处理过程中失败的 manga id（逐条隔离，不影响其他条目）。 */
        val failedIds: List<Long>,
    )

    /**
     * @param mangaIds 需要同步的 manga id 列表
     * @param bidirectional 为 true 时先强制远端刷新覆盖本地；false 时保持原有 max 策略
     */
    suspend operator fun invoke(mangaIds: List<Long>, bidirectional: Boolean = false): Result {
        val failedIds = mutableListOf<Long>()

        for (mangaId in mangaIds) {
            runCatching {
                // 1. 远端 → 本地：保持既有 max 策略（只认 EnhancedTracker、只增不回退）。
                getTracks.await(mangaId).forEach { track ->
                    val service = trackerManager.get(track.trackerId) ?: return@forEach
                    if (!service.isLoggedIn) return@forEach
                    syncChapterProgressWithTrack.await(mangaId, track, service)
                }

                // 2. 双向模式：强制远端刷新覆盖本地。失败项也按 manga 维度计入 failedIds。
                if (bidirectional) {
                    refreshTracks.await(mangaId).forEach { (_, error) ->
                        if (error != null && mangaId !in failedIds) failedIds += mangaId
                    }
                }

                // 3. 本地 → 远端：用本地最大已读章节调用现有 TrackChapter（内部自行过滤无变化与失败排队）。
                val localLastRead = getChaptersByMangaId.await(mangaId)
                    .filter { it.read && it.isRecognizedNumber }
                    .maxOfOrNull { it.chapterNumber }
                if (localLastRead != null) {
                    trackChapter.await(context, mangaId, localLastRead)
                }
            }.onFailure { e ->
                logcat(LogPriority.WARN, e) { "SyncAllTracks failed for mangaId=$mangaId" }
                failedIds += mangaId
            }
        }

        return Result(
            updatedCount = mangaIds.size - failedIds.distinct().size,
            failedIds = failedIds.distinct(),
        )
    }
}
