package io.github.lumenridge.shiftcue.domain.update

/** SemVer precedence ignores build metadata. Numeric identifiers may exceed Long.MAX_VALUE. */
internal class SemanticVersion private constructor(
    private val core: List<String>,
    private val prerelease: List<String>,
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int {
        for (i in core.indices) {
            val order = compareNumber(core[i], other.core[i])
            if (order != 0) return order
        }
        if (prerelease.isEmpty() != other.prerelease.isEmpty()) {
            return if (prerelease.isEmpty()) 1 else -1
        }
        for (i in 0 until minOf(prerelease.size, other.prerelease.size)) {
            val a = prerelease[i]
            val b = other.prerelease[i]
            if (a == b) continue
            val aNumeric = a.isNumeric()
            val bNumeric = b.isNumeric()
            return when {
                aNumeric && bNumeric -> compareNumber(a, b)
                aNumeric -> -1
                bNumeric -> 1
                else -> a.compareTo(b)
            }
        }
        return prerelease.size.compareTo(other.prerelease.size)
    }

    companion object {
        private val identifier = Regex("[0-9A-Za-z-]+")

        fun parse(raw: String): SemanticVersion? {
            val version = if (raw.startsWith('v', ignoreCase = true)) raw.drop(1) else raw
            val base = version.substringBefore('+')
            if ('+' in version && !version.substringAfter('+').split('.').all(identifier::matches)) {
                return null
            }
            val core = base.substringBefore('-').split('.')
            if (core.size != 3 || !core.all { it.isNumeric() && !it.hasLeadingZero() }) return null
            val prerelease = if ('-' in base) base.substringAfter('-').split('.') else emptyList()
            if (!prerelease.all { identifier.matches(it) && !(it.isNumeric() && it.hasLeadingZero()) }) {
                return null
            }
            return SemanticVersion(core, prerelease)
        }

        private fun String.isNumeric() = isNotEmpty() && all { it in '0'..'9' }
        private fun String.hasLeadingZero() = length > 1 && first() == '0'

        private fun compareNumber(a: String, b: String): Int =
            if (a.length == b.length) a.compareTo(b) else a.length.compareTo(b.length)
    }
}
