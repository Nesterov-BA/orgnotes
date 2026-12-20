package io.github.nesterovba.orgnotes.data

internal data class RelativePath(val depth: Int, val names: List<String>)

// Resolve dot segments before querying SAF. Never split, append to or decode a document ID.
internal fun resolveRelativePath(path: String, parentDepth: Int): RelativePath? {
    if (path.length !in 1..2048 || path.startsWith('~') || path != path.trim() ||
        path.any { it.isISOControl() || it in "\\:%?#" }
    ) return null
    val parts = path.split('/')
    if (parts.size > 64 || parts.last() == "." || parts.last() == "..") return null
    var depth = parentDepth
    val names = mutableListOf<String>()
    for (part in parts) {
        when (part) {
            "", ".stfolder", ".stversions" -> return null
            "." -> continue
            ".." -> if (names.isNotEmpty()) names.removeAt(names.lastIndex) else if (--depth < 0) return null
            else -> names.add(part)
        }
    }
    return RelativePath(depth, names)
}
