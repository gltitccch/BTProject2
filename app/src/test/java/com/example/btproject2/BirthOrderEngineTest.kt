package com.example.btproject2

import com.example.btproject2.engine.BirthOrderEngine
import com.example.btproject2.engine.ConflictScanner
import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BirthOrderEngineTest {

    @Test
    fun sortSiblings_withoutBirthDates_honorsExplicitBirthOrderOverAlphabetical() {
        val ana = Person(id = "c3", firstName = "Ana", lastName = "Russell", gender = "Female", birthOrder = 3)
        val jose = Person(id = "c2", firstName = "Jose", lastName = "Russell", gender = "Male", birthOrder = 2)
        val rosa = Person(id = "c1", firstName = "Rosa", lastName = "Russell", gender = "Female", birthOrder = 1)

        val sorted = BirthOrderEngine.sortSiblings(listOf(ana, jose, rosa))
        assertEquals(listOf("c1", "c2", "c3"), sorted.map { it.id })
    }

    @Test
    fun sortSiblings_sameBirthYear_ordersByFullMonthAndDay() {
        val beatrice = Person(id = "b", firstName = "Beatrice", lastName = "Russell", gender = "Female", birthDate = "1991-11-28")
        val samuel = Person(id = "s", firstName = "Samuel", lastName = "Russell", gender = "Male", birthDate = "1991-01-12")
        val clara = Person(id = "c", firstName = "Clara", lastName = "Russell", gender = "Female", birthDate = "1994-06-14")

        val sorted = BirthOrderEngine.sortSiblings(listOf(clara, beatrice, samuel))
        assertEquals(listOf("s", "b", "c"), sorted.map { it.id })
    }

    @Test
    fun twins_orderByMultipleBirthSequence_andClusterWithIdenticalFlag() {
        val leo = Person(id = "leo", firstName = "Leo", lastName = "Russell", gender = "Male", birthDate = "2016-05-10", birthOrder = 1)
        val anna = Person(
            id = "anna", firstName = "Anna", lastName = "Russell", gender = "Female",
            birthDate = "2019-08-14", birthOrder = 2, birthType = "Twin", multipleBirthOrder = 2, isIdenticalTwin = true
        )
        val zara = Person(
            id = "zara", firstName = "Zara", lastName = "Russell", gender = "Female",
            birthDate = "2019-08-14", birthOrder = 2, birthType = "Twin", multipleBirthOrder = 1, isIdenticalTwin = true
        )

        val sorted = BirthOrderEngine.sortSiblings(listOf(anna, zara, leo))
        assertEquals(listOf("leo", "zara", "anna"), sorted.map { it.id })

        val clusters = BirthOrderEngine.detectMultipleBirthClusters(sorted)
        assertEquals(1, clusters.size)
        assertEquals(listOf("zara", "anna"), clusters[0].memberIds)
        assertEquals("Twin", clusters[0].birthType)
        assertTrue(clusters[0].isIdentical)
    }

    @Test
    fun treeGridLayout_placesTwinsAndBirthOrderedSiblingsLeftToRight() {
        val father = Person(id = "f1", firstName = "Augustine", lastName = "Russell", gender = "Male", birthDate = "1988-01-01", spouseId = "m1")
        val mother = Person(id = "m1", firstName = "Victoria", lastName = "Hayes", gender = "Female", birthDate = "1990-01-01", spouseId = "f1")
        val leo = Person(id = "c1", firstName = "Leo", lastName = "Russell", gender = "Male", birthDate = "2016-05-10", fatherId = "f1", motherId = "m1", birthOrder = 1)
        val anna = Person(
            id = "c3", firstName = "Anna", lastName = "Russell", gender = "Female",
            birthDate = "2019-08-14", fatherId = "f1", motherId = "m1",
            birthOrder = 2, birthType = "Twin", multipleBirthOrder = 2
        )
        val zara = Person(
            id = "c2", firstName = "Zara", lastName = "Russell", gender = "Female",
            birthDate = "2019-08-14", fatherId = "f1", motherId = "m1",
            birthOrder = 2, birthType = "Twin", multipleBirthOrder = 1
        )

        val layout = TreeGridLayoutEngine.computeLayout(
            persons = listOf(father, mother, anna, zara, leo)
        )
        val leoSlot = layout.nodeByPersonId["c1"]!!.colSlot
        val zaraSlot = layout.nodeByPersonId["c2"]!!.colSlot
        val annaSlot = layout.nodeByPersonId["c3"]!!.colSlot

        assertTrue("Leo (2016) must be left of Zara (2019 Twin 1)", leoSlot < zaraSlot)
        assertTrue("Zara (Twin 1) must be left of Anna (Twin 2)", zaraSlot < annaSlot)
    }

    @Test
    fun findBirthOrderConflicts_detectsChronologicalInversionAndSuggestsFix() {
        val mom = Person(id = "mom", firstName = "Margaret", lastName = "Bennett", gender = "Female", birthDate = "1962-01-01")
        val mark = Person(id = "mark", firstName = "Mark", lastName = "Russell", gender = "Male", birthDate = "1994-03-18", motherId = "mom", birthOrder = 2)
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Russell", gender = "Female", birthDate = "1998-07-02", motherId = "mom", birthOrder = 1)

        val conflicts = BirthOrderEngine.findBirthOrderConflicts(listOf(mom, mark, elena))
        assertEquals(1, conflicts.size)
        assertEquals("elena", conflicts[0].youngerMarkedEarlier.id)
        assertEquals("mark", conflicts[0].olderMarkedLater.id)
        assertEquals(1, conflicts[0].suggestedOrders["mark"])
        assertEquals(2, conflicts[0].suggestedOrders["elena"])

        val scannerConflicts = ConflictScanner().scanAll(listOf(mom, mark, elena))
        assertTrue(scannerConflicts.any { it.type == "birth_order_mismatch" && it.severity == "warning" })
    }

    @Test
    fun findAutoTwinSuggestions_suggestsTwinsForSameMotherAndExactBirthday() {
        val mom = Person(id = "mom", firstName = "Victoria", lastName = "Hayes", gender = "Female", birthDate = "1990-01-01")
        val a = Person(id = "a", firstName = "Zara", lastName = "Russell", gender = "Female", birthDate = "2019-08-14", motherId = "mom")
        val b = Person(id = "b", firstName = "Aria", lastName = "Russell", gender = "Female", birthDate = "2019-08-14", motherId = "mom")

        val suggestions = BirthOrderEngine.findAutoTwinSuggestions(listOf(mom, a, b))
        assertEquals(1, suggestions.size)
        assertEquals("2019-08-14", suggestions[0].sharedBirthDate)
        assertFalse(a.isMultipleBirth())
    }

    @Test
    fun formatters_produceCleanOrdinalsAndProfileLabels() {
        assertEquals("1st", BirthOrderEngine.formatOrdinal(1))
        assertEquals("2nd", BirthOrderEngine.formatOrdinal(2))
        assertEquals("3rd", BirthOrderEngine.formatOrdinal(3))
        assertEquals("4th", BirthOrderEngine.formatOrdinal(4))
        assertEquals("11th", BirthOrderEngine.formatOrdinal(11))
        assertEquals("21st", BirthOrderEngine.formatOrdinal(21))

        val identicalTwin = Person(
            id = "t1", firstName = "Zara", lastName = "Russell",
            birthOrder = 2, birthType = "Twin", multipleBirthOrder = 1, isIdenticalTwin = true
        )
        assertEquals("2nd Child · Identical Twin (1st born)", BirthOrderEngine.formatProfileBirthOrderLabel(identicalTwin))
        assertEquals("Twin 1", BirthOrderEngine.formatCompactRankChip(identicalTwin, listOf(identicalTwin)))
    }
}
