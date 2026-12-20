package io.github.nesterovba.orgnotes.session

import io.github.nesterovba.orgnotes.data.DocumentResult

internal data class TreeEntry(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val parents: List<String> = emptyList(),
)

internal sealed interface TreeRow {
    val depth: Int
    data class Item(val entry: TreeEntry, override val depth: Int, val expanded: Boolean) : TreeRow
    data class Status(val parents: List<String>, val kind: Kind) : TreeRow {
        val parent get() = parents.lastOrNull()
        override val depth get() = parents.size
    }
    enum class Kind { LOADING, EMPTY, ERROR }
}

// A null parent denotes the selected root. Only expanded branches request children.
internal class FileTree(initialExpansion: Set<String>) {
    var expanded = initialExpansion
        private set
    private val cache = mutableMapOf<String?, DocumentResult<List<TreeEntry>>>()

    fun toggle(id: String) {
        expanded = if (id in expanded) expanded - id else expanded + id
    }

    fun refresh() {
        cache.clear()
    }

    fun retry(parent: String?) {
        cache.remove(parent)
    }

    fun loaded(parent: String?, result: DocumentResult<List<TreeEntry>>) {
        cache[parent] = result
    }

    fun rows(): List<TreeRow> = buildList {
        val seen = mutableSetOf<String>()
        fun appendChildren(parents: List<String>) {
            val parent = parents.lastOrNull()
            when (val children = cache[parent]) {
                null -> add(TreeRow.Status(parents, TreeRow.Kind.LOADING))
                is DocumentResult.Error -> add(TreeRow.Status(parents, TreeRow.Kind.ERROR))
                is DocumentResult.Success -> {
                    if (children.value.isEmpty()) add(TreeRow.Status(parents, TreeRow.Kind.EMPTY))
                    for (entry in children.value) {
                        if (!seen.add(entry.id)) continue
                        val open = entry.isDirectory && entry.id in expanded
                        add(TreeRow.Item(entry, parents.size, open))
                        if (open) appendChildren(parents + entry.id)
                    }
                }
            }
        }
        appendChildren(emptyList())
    }
}

internal fun visibleEntries(entries: List<TreeEntry>): List<TreeEntry> =
    entries.filter { entry ->
        if (entry.isDirectory) entry.name != ".stfolder" && entry.name != ".stversions"
        else entry.name.endsWith(".org", ignoreCase = true)
    }.sortedWith(
        compareByDescending<TreeEntry> { it.isDirectory }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            .thenBy { it.name }
            .thenBy { it.id },
    )
