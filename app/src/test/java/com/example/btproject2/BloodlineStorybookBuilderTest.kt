package com.example.btproject2

import com.example.btproject2.engine.BloodlineStateEngine
import com.example.btproject2.engine.BloodlineStorybookBuilder
import com.example.btproject2.engine.StorybookChapterKind
import com.example.btproject2.models.Person
import org.junit.Assert.*
import org.junit.Test

class BloodlineStorybookBuilderTest {

    @Test
    fun `1_multiGenerationMember_producesAllFiveAdaptiveChapters_withRealStepChains`() {
        val jose = Person(id = "jose", firstName = "Jose", lastName = "Bugarin", gender = "Male", spouseId = "rosario")
        val rosario = Person(id = "rosario", firstName = "Rosario", lastName = "Ramos", gender = "Female", spouseId = "jose")

        val antonio = Person(id = "antonio", firstName = "Antonio", lastName = "Bugarin", gender = "Male", fatherId = "jose", motherId = "rosario", spouseId = "elena")
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Santos", gender = "Female", spouseId = "antonio")
        val clara = Person(id = "clara", firstName = "Clara", lastName = "Bugarin", gender = "Female", fatherId = "jose", motherId = "rosario", spouseId = "eduardo")
        val eduardo = Person(id = "eduardo", firstName = "Eduardo", lastName = "Bautista", gender = "Male", spouseId = "clara")

        val renzy = Person(id = "renzy", firstName = "Renzy", lastName = "Bugarin", gender = "Male", fatherId = "antonio", motherId = "elena", spouseId = "camille")
        val camille = Person(id = "camille", firstName = "Camille", lastName = "Doromal", gender = "Female", spouseId = "renzy")
        val gabriel = Person(id = "gabriel", firstName = "Gabriel", lastName = "Bugarin", gender = "Male", fatherId = "antonio", motherId = "elena")
        val marco = Person(id = "marco", firstName = "Marco", lastName = "Bautista", gender = "Male", fatherId = "eduardo", motherId = "clara")

        val mateo = Person(id = "mateo", firstName = "Mateo", lastName = "Bugarin", gender = "Male", fatherId = "renzy", motherId = "camille")
        val paolo = Person(id = "paolo", firstName = "Paolo", lastName = "Bautista", gender = "Male", fatherId = "marco")

        val map = listOf(jose, rosario, antonio, elena, clara, eduardo, renzy, camille, gabriel, marco, mateo, paolo).associateBy { it.id }
        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(map)
        val scan = BloodlineStateEngine.scanWholeBloodlineBatched("renzy", snap)
        val book = BloodlineStorybookBuilder.build(scan, map)

        assertEquals(5, book.chapters.size)
        assertEquals(
            listOf(
                StorybookChapterKind.OVERVIEW,
                StorybookChapterKind.DIRECT_50,
                StorybookChapterKind.CLOSE_25_12,
                StorybookChapterKind.EXTENDED_5_PLUS,
                StorybookChapterKind.MARRIAGE
            ),
            book.chapters.map { it.kind }
        )

        // Direct chapter contains Antonio, Elena, Gabriel, Mateo all at 50%
        val directNames = book.chapters[1].members.map { it.person.firstName }.toSet()
        assertTrue(directNames.containsAll(setOf("Antonio", "Elena", "Gabriel", "Mateo")))
        assertTrue(book.chapters[1].members.all { it.bloodPercentText == "50%" })

        // Close branch chapter contains grandparents, Aunt Clara (25%), and First Cousin Marco (12.5%)
        val marcoItem = book.chapters[2].members.first { it.person.id == "marco" }
        assertEquals("12.5%", marcoItem.bloodPercentText)
        assertEquals(4, marcoItem.entry.civilDegree)
        assertTrue(marcoItem.entry.stepNodeIds.contains("renzy"))
        assertTrue(marcoItem.entry.stepNodeIds.contains("marco"))
        assertTrue(marcoItem.formulaExplanation.contains("2 steps up + 2 steps down"))

        // Extended chapter contains Paolo at 6.25% (5th degree)
        val paoloItem = book.chapters[3].members.first { it.person.id == "paolo" }
        assertEquals("6.25%", paoloItem.bloodPercentText)
        assertEquals(5, paoloItem.entry.civilDegree)

        // Final Marriage chapter ends with Highlight CTA and contains Camille & Eduardo at 0%
        assertTrue(book.chapters[4].isFinal)
        assertEquals("Highlight on Interactive Tree ↗", book.chapters[4].nextButtonLabel)
        assertTrue(book.chapters[4].members.any { it.person.id == "camille" && it.bloodPercentText == "0%" })
    }

    @Test
    fun `2_marriedInParentWithoutAncestors_producesThreeAdaptiveChapters_skippingEmptyOnes`() {
        val jose = Person(id = "jose", firstName = "Jose", lastName = "Bugarin", gender = "Male")
        val miguel = Person(id = "miguel", firstName = "Miguel", lastName = "Santos", gender = "Male", fatherId = "jose", spouseId = "lorraine")
        val lorraine = Person(id = "lorraine", firstName = "Lorraine", lastName = "Abad-Santos", gender = "Female", spouseId = "miguel")
        val cynthia = Person(id = "cynthia", firstName = "Cynthia", lastName = "Santos", gender = "Female", fatherId = "miguel", motherId = "lorraine")
        val ethan = Person(id = "ethan", firstName = "Ethan", lastName = "Santos", gender = "Male", fatherId = "miguel", motherId = "lorraine")

        val map = listOf(jose, miguel, lorraine, cynthia, ethan).associateBy { it.id }
        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(map)
        val scan = BloodlineStateEngine.scanWholeBloodlineBatched("lorraine", snap)
        val book = BloodlineStorybookBuilder.build(scan, map)

        assertEquals(3, book.chapters.size)
        assertEquals(
            listOf(StorybookChapterKind.OVERVIEW, StorybookChapterKind.DIRECT_50, StorybookChapterKind.MARRIAGE),
            book.chapters.map { it.kind }
        )
        assertEquals("CHAPTER 1 · OVERVIEW", book.chapters[0].eyebrow)
        assertEquals("CHAPTER 2 · DIRECT LINE (50%)", book.chapters[1].eyebrow)
        assertEquals("CHAPTER 3 · 0% SHARED BLOOD", book.chapters[2].eyebrow)
        assertEquals(2, book.totalBloodCount)
        assertEquals(2, book.totalNonBloodCount)
    }

    @Test
    fun `3_soloMember_producesSafeSingleCoverChapter`() {
        val solo = Person(id = "solo", firstName = "Elena", lastName = "Cruz", gender = "Female")
        val map = mapOf("solo" to solo)
        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(map)
        val scan = BloodlineStateEngine.scanWholeBloodlineBatched("solo", snap)
        val book = BloodlineStorybookBuilder.build(scan, map)

        assertEquals(1, book.chapters.size)
        assertEquals(StorybookChapterKind.OVERVIEW, book.chapters.first().kind)
        assertTrue(book.chapters.first().isFinal)
    }
}
