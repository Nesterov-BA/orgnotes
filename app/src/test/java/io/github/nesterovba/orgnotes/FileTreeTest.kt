package io.github.nesterovba.orgnotes

import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.session.FileTree
import io.github.nesterovba.orgnotes.session.TreeEntry
import io.github.nesterovba.orgnotes.session.TreeRow
import io.github.nesterovba.orgnotes.session.visibleEntries
import org.junit.Assert.assertEquals
import org.junit.Test

class FileTreeTest {
    private val math = TreeEntry("1", "Mathematics", true)
    private val algebra = TreeEntry("2", "Algebra", true)
    private val topology = TreeEntry("3", "Topology", true)
    private val groups = TreeEntry("4", "Groups.org", false)

    @Test
    fun t008_sortsFoldersFirstAndKeepsRealNames() {
        val names = visibleEntries(listOf(
            TreeEntry("5", "日本語", true),
            TreeEntry("6", "заметка с пробелами.org", false),
            TreeEntry("7", "a.ORG", false),
            TreeEntry("8", "assets", true),
            TreeEntry("9", "diagram.png", false),
            math, groups,
        )).map { it.name }
        assertEquals(listOf("assets", "Mathematics", "日本語", "a.ORG", "Groups.org", "заметка с пробелами.org"), names)
    }

    @Test
    fun t008_preservesNestedExpansionAndDistinctDocumentsOnRestore() {
        val tree = FileTree(setOf(math.id, algebra.id, topology.id))
        tree.loaded(null, DocumentResult.Success(listOf(math)))
        tree.loaded(math.id, DocumentResult.Success(listOf(algebra, topology)))
        tree.loaded(algebra.id, DocumentResult.Success(listOf(groups)))
        tree.loaded(topology.id, DocumentResult.Success(listOf(groups.copy(id = "5"))))
        val expected = tree.rows().filterIsInstance<TreeRow.Item>()
        assertEquals(listOf("1", "2", "4", "3", "5"), expected.map { it.entry.id })
        assertEquals(listOf(0, 1, 2, 1, 2), expected.map { it.depth })
        tree.toggle(math.id)
        assertEquals(listOf(TreeRow.Item(math, 0, false)), tree.rows())
        tree.toggle(math.id)
        assertEquals(expected, tree.rows())
    }

    @Test
    fun t018_providesOrderedFolderIdsForNestedRequests() {
        val tree = FileTree(setOf(math.id, algebra.id))
        tree.loaded(null, DocumentResult.Success(listOf(math)))
        tree.loaded(math.id, DocumentResult.Success(listOf(algebra)))
        val request = tree.rows().last() as TreeRow.Status
        assertEquals(listOf(math.id, algebra.id), request.parents)
        assertEquals(algebra.id, request.parent)
    }

    @Test
    fun t009_hidesOnlyServiceFoldersAndNonNotesWithoutMutatingSource() {
        val source = listOf(
            TreeEntry("1", ".stfolder", true),
            TreeEntry("2", ".stversions", true),
            TreeEntry("3", ".syncthing.Inbox.org.tmp", false),
            TreeEntry("4", "~syncthing~Inbox.org.tmp", false),
            TreeEntry("5", ".stignore", false),
            TreeEntry("6", ".notes", true),
            TreeEntry("7", "Inbox.sync-conflict-20260101-000000-ABC.org", false),
            TreeEntry("8", ".hidden.org", false),
        )
        assertEquals(listOf("6", "8", "7"), visibleEntries(source).map { it.id })
        assertEquals(8, source.size)
    }

    @Test
    fun t009_requestsOnlyVisibleBranchesAndCachesLoadedChildren() {
        val tree = FileTree(emptySet())
        fun requests() = tree.rows().filterIsInstance<TreeRow.Status>()
            .filter { it.kind == TreeRow.Kind.LOADING }.map { it.parent }
        assertEquals(listOf(null), requests())
        tree.loaded(null, DocumentResult.Success(listOf(algebra, topology)))
        assertEquals(emptyList<String>(), requests())
        tree.toggle(algebra.id)
        assertEquals(listOf(algebra.id), requests())
        tree.loaded(algebra.id, DocumentResult.Error.PROVIDER)
        assertEquals(TreeRow.Status(listOf(algebra.id), TreeRow.Kind.ERROR), tree.rows()[1])
        tree.retry(algebra.id)
        assertEquals(listOf(algebra.id), requests())
        tree.loaded(algebra.id, DocumentResult.Success(emptyList()))
        tree.toggle(algebra.id)
        tree.toggle(algebra.id)
        assertEquals(TreeRow.Status(listOf(algebra.id), TreeRow.Kind.EMPTY), tree.rows()[1])
        assertEquals(emptyList<String>(), requests())
    }

    @Test
    fun t011_refreshDropsCachedChildrenAndKeepsExpandedBranches() {
        val tree = FileTree(setOf(math.id))
        tree.loaded(null, DocumentResult.Success(listOf(math)))
        tree.loaded(math.id, DocumentResult.Success(listOf(groups)))
        tree.loaded(algebra.id, DocumentResult.Success(listOf(groups)))

        tree.refresh()
        assertEquals(listOf(TreeRow.Status(emptyList(), TreeRow.Kind.LOADING)), tree.rows())
        tree.loaded(null, DocumentResult.Success(listOf(math, algebra)))
        assertEquals(TreeRow.Status(listOf(math.id), TreeRow.Kind.LOADING), tree.rows()[1])
        val renamed = groups.copy(name = "Renamed.org")
        tree.loaded(math.id, DocumentResult.Success(listOf(renamed)))
        assertEquals(TreeRow.Item(renamed, 1, false), tree.rows()[1])
        tree.toggle(algebra.id)
        assertEquals(TreeRow.Status(listOf(algebra.id), TreeRow.Kind.LOADING), tree.rows().last())

        tree.refresh()
        tree.loaded(null, DocumentResult.Success(emptyList()))
        assertEquals(listOf(TreeRow.Status(emptyList(), TreeRow.Kind.EMPTY)), tree.rows())
    }
}
