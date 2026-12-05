package tachiyomi.domain.category.interactor

import dev.zacsweers.metro.Inject
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.repository.CategoryRepository

/**
 * P0: 设置/清除分组的中文备注名。空字符串按清除处理（存 null）。
 * 写法照抄 RenameCategory（同款 Result 密封类 + 失败记 logcat）。
 */
@Inject
class SetCategoryAlias(
    private val categoryRepository: CategoryRepository,
) {

    suspend fun await(categoryId: Long, alias: String?): Result {
        return try {
            categoryRepository.updateAlias(
                categoryId = categoryId,
                alias = alias?.trim()?.takeIf { it.isNotEmpty() },
            )
            Result.Success
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            Result.InternalError(e)
        }
    }

    sealed interface Result {
        data object Success : Result
        data class InternalError(val error: Throwable) : Result
    }
}
