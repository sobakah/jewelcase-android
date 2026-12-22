package io.github.sobakah.jewelcase.mobile.nas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names the NAS's files get on the phone. */
class PhoneNamesTest {
    private fun names(vararg nas: String, phone: Set<String> = emptySet()) =
        PhoneNames.of(nas.map { RemoteFile(it, 1, 1) }, phone).associate { it.nasPath to it.path }

    @Test
    fun whatAndroidCantStoreBecomesAnUnderscore() = assertEquals(
        mapOf("A/Album: Live/Who?.flac" to "A/Album_ Live/Who_.flac", "A/Ünï & co.flac" to "A/Ünï & co.flac"),
        names("A/Album: Live/Who?.flac", "A/Ünï & co.flac")
    )

    @Test
    fun foldersThatDifferOnlyInCaseAreOneAndThePhonesSpellingStays() {
        assertEquals(
            mapOf("TWICE/a.flac" to "TWICE/a.flac", "Twice/b.flac" to "TWICE/b.flac"),
            names("TWICE/a.flac", "Twice/b.flac")
        )
        assertEquals(
            mapOf("TWICE/a.flac" to "Twice/a.flac", "TWICE/New/B.flac" to "Twice/New/B.flac"),
            names("TWICE/a.flac", "TWICE/New/B.flac", phone = setOf("Twice/a.flac"))
        )
        // An accent written as a letter of its own, and as one added to it (a NAS filled from a Mac).
        assertEquals(
            mapOf("Beyonce\u0301/a.flac" to "Beyonc\u00e9/a.flac"),
            names("Beyonce\u0301/a.flac", phone = setOf("Beyonc\u00e9/x.flac"))
        )
    }

    @Test
    fun twoFilesNeverGetOneName() = assertEquals(
        mapOf("A/Who_.flac" to "A/Who_.flac", "A/Who:.flac" to "A/Who_ (2).flac", "A/Who?.flac" to "A/Who_ (3).flac"),
        names("A/Who?.flac", "A/Who_.flac", "A/Who:.flac")
    )

    @Test
    fun aLongNameLeavesRoomForThePartFilesPrefixAndKeepsItsExtension() {
        val name = names("A/" + "春".repeat(83) + ".flac").values.single().substringAfterLast('/')
        assertTrue(name, (SafPullTarget.PART + name).toByteArray().size <= 255)
        assertTrue(name, name.startsWith("春春") && name.endsWith("春.flac"))
    }
}
