package io.github.lumenridge.shiftcue.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticVersionTest {
    @Test
    fun comparesNumericPartsAndPrereleaseIdentifiersBySemVerPrecedence() {
        val versions = listOf(
            "v1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta",
            "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0",
            "1.0.1-dev", "1.0.9", "1.0.10", "1.9.0", "V1.10.0", "2.0.0",
            "100000000000000000000.0.0",
        )
        versions.zipWithNext { left, right ->
            val a = requireNotNull(SemanticVersion.parse(left))
            val b = requireNotNull(SemanticVersion.parse(right))
            assertTrue("$left < $right", a < b && b > a)
        }
    }

    @Test
    fun ignoresPrefixAndBuildMetadataForPrecedence() {
        val a = requireNotNull(SemanticVersion.parse("v1.2.3-fix.4+001"))
        val b = requireNotNull(SemanticVersion.parse("V1.2.3-fix.4+build.2"))
        assertEquals(0, a.compareTo(b))
    }

    @Test
    fun rejectsInvalidVersions() {
        listOf(
            "", "v1", "1.0", "vV1.0.0", "01.0.0", "v1.0.0.0", "1.0.0-", "1.0.0-01",
            "1.0.0-rc..1", "1.0.0+", "1.0.0+build+", "1.0.0-rc_2", "1.0.0-新版",
        ).forEach { assertNull(it, SemanticVersion.parse(it)) }
    }
}
