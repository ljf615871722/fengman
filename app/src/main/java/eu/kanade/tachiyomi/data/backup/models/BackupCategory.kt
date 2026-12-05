package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import tachiyomi.domain.category.model.Category

@Serializable
class BackupCategory(
    @ProtoNumber(1) var name: String,
    @ProtoNumber(2) var order: Long = 0,
    @ProtoNumber(3) var id: Long = 0,
    // @ProtoNumber(3) val updateInterval: Int = 0, 1.x value not used in 0.x
    // P0: 分组中文备注名；新字段用空闲编号 4。旧备份里没有这字段，protobuf 解出来是 null，不报错；旧版应用读新备份会忽略未知字段。
    @ProtoNumber(4) var alias: String? = null,
    @ProtoNumber(100) var flags: Long = 0,
)

val backupCategoryMapper = { category: Category ->
    BackupCategory(
        id = category.id,
        name = category.name,
        order = category.order,
        flags = category.flags,
        alias = category.alias,
    )
}
