package io.github.lumenridge.shiftcue.domain.update

private val digest = Regex("[0-9a-fA-F]{64}")
private val gnu = Regex("""($digest)[ \t]+\*?(.+)""")
private val bsd = Regex("""SHA-?256\s*\((.+)\)\s*=\s*($digest)""", RegexOption.IGNORE_CASE)

internal fun checksumForApk(text: String, apkName: String): String? {
    val contents = text.removePrefix("\uFEFF").trim()
    if (digest.matches(contents)) return contents.lowercase()

    var selected: String? = null
    for (entry in contents.lineSequence()) {
        val line = entry.trim()
        val (hash, name) = gnu.matchEntire(line)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: bsd.matchEntire(line)?.let { it.groupValues[2] to it.groupValues[1] }
            ?: continue
        if (name.removePrefix("./") != apkName) continue
        if (selected != null && !selected.equals(hash, ignoreCase = true)) return null
        selected = hash.lowercase()
    }
    return selected
}
