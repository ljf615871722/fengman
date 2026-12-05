package tachiyomi.domain.category.model

data class NewCategory(
    val name: String,
    val flags: Long,
    // P0: 备注名进备份——新建分组时一并带上 alias；带默认值，旧的构造调用不用改。
    val alias: String? = null,
)
