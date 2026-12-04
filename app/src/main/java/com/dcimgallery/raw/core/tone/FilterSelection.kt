package com.dcimgallery.raw.core.tone

data class FilterSelection(val id: String, val strength: Int)

internal val FilterSelection?.hasEffect: Boolean
    get() = this != null && strength > 0 && FilterCatalog[id] != null

internal const val DefaultFilterStrength = 70

internal enum class FilterCollection(val label: String) {
    ALL("全部"), PIXCAKE("PixCake"), ARCHIVE("LUT Archive"), COLORREPS("ColorReps"),
}

internal data class PhotoFilter(val id: String, val name: String, val collection: FilterCollection, val group: String)

internal object FilterCatalog {
    // Saved edits reference these IDs. A changed color table gets a new versioned ID.
    val entries = bundledFilters
    private val byId = entries.associateBy { it.id }
    private val byCollection = entries.groupBy { it.collection }
    private val byGroup = byCollection.mapValues { (_, filters) -> filters.groupBy { it.group } }
    private val featured = featuredPixCakeIds.map(byId::getValue)

    operator fun get(id: String?) = byId[id]

    fun groups(collection: FilterCollection): List<String> {
        val groups = byGroup[collection].orEmpty().keys.toList()
        return if (collection == FilterCollection.PIXCAKE) listOf("热门") + groups else groups
    }

    fun choices(collection: FilterCollection, group: String?): List<PhotoFilter> = when {
        collection == FilterCollection.ALL -> entries
        group == null -> byCollection[collection].orEmpty()
        collection == FilterCollection.PIXCAKE && group == "热门" -> featured
        else -> byGroup[collection]?.get(group).orEmpty()
    }
}
