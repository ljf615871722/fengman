package eu.kanade.tachiyomi.data.backup.restore.restorers

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.library.service.LibraryPreferences

@Inject
class CategoriesRestorer(
    private val categoryRepository: CategoryRepository,
    private val getCategories: GetCategories,
    private val libraryPreferences: LibraryPreferences,
) {

    suspend operator fun invoke(backupCategories: List<BackupCategory>) {
        if (backupCategories.isEmpty()) return

        val dbCategories = getCategories.await()
        val dbCategoryNames = dbCategories.mapTo(HashSet()) { it.name }

        val newCategories = backupCategories
            .filter { it.name !in dbCategoryNames }
            .sortedBy { it.order }
        categoryRepository.insertAll(newCategories.map { NewCategory(name = it.name, flags = it.flags, alias = it.alias) })

        // P0: 备注名进备份——备份里已有同名分组的，也写回 alias。
        // 只写备份里带了 alias 的：旧备份没这字段，解出来是 null；null 无法区分“没设备注”和“没这字段”，
        // 所以恢复时不清除已有备注（否则恢复旧备份会把现有备注清掉）。flags 仍按原有逻辑，不动已有分组。
        val dbCategoriesByName = dbCategories.associateBy { it.name }
        backupCategories
            .filter { it.name in dbCategoryNames }
            .forEach { backupCategory ->
                val alias = backupCategory.alias
                val existing = dbCategoriesByName.getValue(backupCategory.name)
                if (alias != null && alias != existing.alias) {
                    categoryRepository.updateAlias(existing.id, alias)
                }
            }

        val flags = buildSet {
            dbCategories.mapTo(this) { it.flags }
            newCategories.mapTo(this) { it.flags }
        }
        libraryPreferences.categorizedDisplaySettings.set(flags.size > 1)
    }
}
