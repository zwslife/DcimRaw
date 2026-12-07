package com.dcimgallery.raw.core.tone

data class FilterSelection(val id: String, val strength: Int)

internal val FilterSelection?.hasEffect: Boolean
    get() = this != null && strength > 0 && FilterCatalog[id] != null

internal const val DefaultFilterStrength = 70

internal enum class FilterCollection(val label: String) {
    ALL("全部"),
    HOT("热门"),
    PORTRAIT("人像"),
    CAMERA("相机模拟"),
    FILM("胶片"),
    CINEMA("电影"),
    LANDSCAPE("风光城市"),
    MOOD("氛围"),
    GUOFENG("国风"),
    BW("黑白"),
}

internal data class PhotoFilter(val id: String, val name: String, val collection: FilterCollection, val group: String)

internal object FilterCatalog {
    // Saved edits reference these IDs. A changed color table gets a new versioned ID.
    val entries = bundledFilters
    private val byId = entries.associateBy { it.id }
    private val byCollection = entries.groupBy { it.collection }
    private val byGroup = byCollection.mapValues { (_, filters) -> filters.groupBy { it.group } }
    private val featured = featuredFilterIds.map(byId::getValue)

    fun canonicalId(id: String): String = legacyFilterAliases[id] ?: id

    operator fun get(id: String?): PhotoFilter? = id?.let { byId[canonicalId(it)] }

    fun groups(collection: FilterCollection): List<String> = when (collection) {
        FilterCollection.ALL, FilterCollection.HOT -> emptyList()
        else -> byGroup[collection].orEmpty().keys.toList()
    }

    fun choices(collection: FilterCollection, group: String?): List<PhotoFilter> = when {
        collection == FilterCollection.ALL -> entries
        collection == FilterCollection.HOT -> featured
        group == null -> byCollection[collection].orEmpty()
        else -> byGroup[collection]?.get(group).orEmpty()
    }

    fun isFeatured(id: String?): Boolean = id != null && canonicalId(id) in featuredFilterIds
}
