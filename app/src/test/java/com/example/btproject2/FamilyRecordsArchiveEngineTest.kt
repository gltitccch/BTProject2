package com.example.btproject2

import com.example.btproject2.models.AttachedDocument
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.example.btproject2.models.VoiceCapsule
import com.example.btproject2.ui.activities.FamilyRecordsActivity
import com.example.btproject2.utils.ArchiveVaultMetrics
import com.example.btproject2.utils.FamilyRecordsArchiveEngine
import com.example.btproject2.utils.HeritageMilestoneEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class FamilyRecordsArchiveEngineTest {

    private fun sampleClan(): List<Person> {
        val ancFather = Person(
            id = "p_anc1",
            firstName = "Alejandro",
            middleName = "Crisologo",
            lastName = "Bugarin",
            suffix = "Sr.",
            gender = "Male",
            birthDate = "1890-03-18",
            birthPlace = "Vigan, Ilocos Sur",
            deathDate = "1955-12-04",
            isLiving = false,
            spouseId = "p_anc2",
            marriageDate = "1914-01-20",
            documents = listOf(
                AttachedDocument(id = "d1", name = "Baptismal Registry", category = "Birth Certificate", uploadedAt = 200L)
            )
        )
        val ancMother = Person(
            id = "p_anc2",
            firstName = "Juana",
            lastName = "Quinto-Bugarin",
            gender = "Female",
            birthDate = "1894-07-29",
            deathDate = "1960-06-18",
            isLiving = false,
            spouseId = "p_anc1",
            marriageDate = "1914-01-20"
        )
        val remarriedSon = Person(
            id = "p_jose",
            firstName = "Jose",
            middleName = "Alejandro",
            lastName = "Bugarin",
            suffix = "Sr.",
            gender = "Male",
            birthDate = "1918-05-15",
            deathDate = "1985-11-20",
            isLiving = false,
            fatherId = "p_anc1",
            motherId = "p_anc2",
            spouseId = "p_carmen",
            formerSpouseIds = listOf("p_rosario"),
            marriageRecords = listOf(
                MarriageRecord(spouseId = "p_rosario", startDate = "1945-06-12", endDate = "1962-03-14", status = "Widowed"),
                MarriageRecord(spouseId = "p_carmen", startDate = "1965-02-10", status = "Active")
            ),
            documents = listOf(
                AttachedDocument(id = "d2", name = "WWII Veteran Paper", category = "Other", uploadedAt = 500L)
            ),
            voiceCapsules = listOf(
                VoiceCapsule(id = "v1", title = "Workshop Days", durationFormatted = "0:42", recordedAt = 300L)
            )
        )
        val firstWife = Person(
            id = "p_rosario",
            firstName = "Rosario",
            lastName = "Ramos-Bugarin",
            gender = "Female",
            birthDate = "1920-10-08",
            deathDate = "1962-03-14",
            isLiving = false,
            marriageRecords = listOf(
                MarriageRecord(spouseId = "p_jose", startDate = "1945-06-12", endDate = "1962-03-14", status = "Widowed")
            )
        )
        val secondWife = Person(
            id = "p_carmen",
            firstName = "Carmen",
            lastName = "Dela Cruz-Bugarin",
            gender = "Female",
            birthDate = "1930-08-22",
            deathDate = "2005-04-01",
            isLiving = false,
            spouseId = "p_jose",
            marriageDate = "1965-02-10"
        )
        val livingSelf = Person(
            id = "p_renzy",
            firstName = "Renzy",
            lastName = "Bugarin",
            gender = "Male",
            birthDate = "1998-06-14",
            birthPlace = "Marikina City",
            isLiving = true,
            fatherId = "p_jose",
            motherId = "p_carmen",
            voiceCapsules = listOf(
                VoiceCapsule(id = "v2", title = "Vigan Stories", promptQuestion = "Remembering Vigan", recordedAt = 600L)
            )
        )
        val incompleteCousin = Person(
            id = "p_mateo",
            firstName = "Mateo",
            lastName = "Bugarin",
            gender = "Male",
            birthDate = "",
            isLiving = true,
            hasTimelineConflict = true
        )
        return listOf(ancFather, ancMother, remarriedSon, firstWife, secondWife, livingSelf, incompleteCousin)
    }

    @Test
    fun resolveFocalSelfPerson_prefersSavedIdThenDisplayName() {
        val clan = sampleClan()
        val bySavedId = FamilyRecordsArchiveEngine.resolveFocalSelfPerson(clan, savedSelfPersonId = "p_renzy", currentUserDisplayName = "Someone Else")
        assertNotNull(bySavedId)
        assertEquals("p_renzy", bySavedId!!.id)

        val byDisplayName = FamilyRecordsArchiveEngine.resolveFocalSelfPerson(clan, savedSelfPersonId = null, currentUserDisplayName = "Renzy Bugarin")
        assertNotNull(byDisplayName)
        assertEquals("p_renzy", byDisplayName!!.id)
    }

    @Test
    fun buildClanChronicle_deduplicatesMarriagesFlagsRemarriageAndAppliesPrivacy() {
        val clan = sampleClan()
        val ownerChronicle = FamilyRecordsArchiveEngine.buildClanChronicle(clan, hideLivingDates = false, hideDeceasedStatus = false)

        // Ensure Alejandro & Juana 1914 marriage is only emitted once
        val mar1914 = ownerChronicle.filter { it.sortYear == 1914 && it.type == FamilyRecordsArchiveEngine.ChronicleEventType.MARRIAGE }
        assertEquals(1, mar1914.size)

        // Ensure Jose's 1965 second marriage is emitted once and marked REMARRIAGE
        val remar1965 = ownerChronicle.filter { it.sortYear == 1965 }
        assertEquals(1, remar1965.size)
        assertEquals(FamilyRecordsArchiveEngine.ChronicleEventType.REMARRIAGE, remar1965.first().type)

        // Ensure living birth (Renzy 1998) is included in Owner view
        assertTrue(ownerChronicle.any { it.primaryPersonId == "p_renzy" && it.type == FamilyRecordsArchiveEngine.ChronicleEventType.BIRTH })

        // Viewer with hideLivingDates = true hides living birth & marriage events
        val maskedChronicle = FamilyRecordsArchiveEngine.buildClanChronicle(clan, hideLivingDates = true, hideDeceasedStatus = false)
        assertFalse(maskedChronicle.any { it.primaryPersonId == "p_renzy" && it.type == FamilyRecordsArchiveEngine.ChronicleEventType.BIRTH })
        assertFalse(maskedChronicle.any { it.type == FamilyRecordsArchiveEngine.ChronicleEventType.MARRIAGE })

        // Viewer with hideDeceasedStatus = true hides memorials
        val noMemorials = FamilyRecordsArchiveEngine.buildClanChronicle(clan, hideLivingDates = false, hideDeceasedStatus = true)
        assertFalse(noMemorials.any { it.type == FamilyRecordsArchiveEngine.ChronicleEventType.MEMORIAL })
    }

    @Test
    fun buildUpcomingFeed_surfacesMemorialsAndRespectsViewerPrivacy() {
        val clan = sampleClan()
        val nov28 = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 28, 8, 0, 0) }
        val feed = FamilyRecordsArchiveEngine.buildUpcomingFeed(clan, withinDays = 10, startCal = nov28)
        assertTrue(feed.any { it.milestone.personId == "p_anc1" && it.monthShort == "DEC" && it.dayOfMonth == "04" })

        val maskedFeed = FamilyRecordsArchiveEngine.buildUpcomingFeed(
            persons = clan,
            withinDays = 10,
            hideLivingDates = true,
            hideDeceasedStatus = true,
            startCal = nov28
        )
        assertEquals(0, maskedFeed.size)
    }

    @Test
    fun buildUpcomingFeed_preFilterMatchesEngineAcrossBirthdaysMemorialsWeddingsLeapAndUndas() {
        val wife = Person(
            id = "p_a_wife",
            firstName = "Elena",
            lastName = "Santos",
            gender = "Female",
            birthDate = "1988-02-29",
            isLiving = true,
            spouseId = "p_b_husband",
            marriageDate = "2010-12-03"
        )
        val husband = Person(
            id = "p_b_husband",
            firstName = "Antonio",
            lastName = "Santos",
            gender = "Male",
            birthDate = "1986-06-15",
            isLiving = true,
            spouseId = "p_a_wife",
            marriageDate = "2010-12-03"
        )
        val decAnc = Person(
            id = "p_anc",
            firstName = "Pedro",
            lastName = "Santos",
            gender = "Male",
            birthDate = "1920-01-01",
            deathDate = "1990-12-04",
            isLiving = false
        )
        val extraNoise = (1..200).map { idx ->
            Person(
                id = "noise_$idx",
                firstName = "Member$idx",
                lastName = "Santos",
                gender = if (idx % 2 == 0) "Female" else "Male",
                birthDate = "1990-07-${String.format("%02d", (idx % 28) + 1)}",
                isLiving = true
            )
        }
        val clan = listOf(wife, husband, decAnc) + extraNoise

        // 1. Wedding (Dec 3) + Memorial (Dec 4) parity on 200+ members
        val nov28 = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 28, 8, 0, 0) }
        val expectedNov = HeritageMilestoneEngine.findUpcomingMilestones(clan, 10, nov28)
        val actualNov = FamilyRecordsArchiveEngine.buildUpcomingFeed(clan, 10, startCal = nov28).map { it.milestone }
        assertEquals(expectedNov, actualNov)

        // 2. Leap day Feb 29 surfaced on Feb 28 in non-leap year 2026
        val feb27 = Calendar.getInstance().apply { set(2026, Calendar.FEBRUARY, 27, 8, 0, 0) }
        val expectedFeb = HeritageMilestoneEngine.findUpcomingMilestones(clan, 2, feb27)
        val actualFeb = FamilyRecordsArchiveEngine.buildUpcomingFeed(clan, 2, startCal = feb27).map { it.milestone }
        assertEquals(expectedFeb, actualFeb)

        // 3. Undas Nov 1 remembrance
        val oct31 = Calendar.getInstance().apply { set(2026, Calendar.OCTOBER, 31, 8, 0, 0) }
        val expectedOct = HeritageMilestoneEngine.findUpcomingMilestones(clan, 2, oct31)
        val actualOct = FamilyRecordsArchiveEngine.buildUpcomingFeed(clan, 2, startCal = oct31).map { it.milestone }
        assertEquals(expectedOct, actualOct)
    }

    @Test
    fun flattenDocumentsAndVoices_filterAndSortNewestFirst() {
        val clan = sampleClan()
        val allDocs = FamilyRecordsArchiveEngine.flattenDocuments(clan)
        assertEquals(2, allDocs.size)
        assertEquals("d2", allDocs[0].document.id)
        assertEquals("d1", allDocs[1].document.id)

        val birthDocs = FamilyRecordsArchiveEngine.flattenDocuments(clan, categoryFilter = "Birth Certificate")
        assertEquals(1, birthDocs.size)
        assertEquals("d1", birthDocs.first().document.id)

        val searchVoices = FamilyRecordsArchiveEngine.flattenVoiceCapsules(clan, rawQuery = "Vigan")
        assertEquals(1, searchVoices.size)
        assertEquals("v2", searchVoices.first().capsule.id)
    }

    @Test
    fun computeArchiveGaps_matchesInsightsMissingParentsAndVaultMetrics() {
        val clan = sampleClan()
        val gaps = FamilyRecordsArchiveEngine.computeArchiveGaps(clan)
        assertEquals(FamilyRecordsActivity.countMissingParents(clan), gaps.missingParents.size)
        assertEquals(ArchiveVaultMetrics.computeCompletenessPercent(clan), gaps.readinessPercent)
        assertTrue(gaps.missingDatesOrConflicts.any { it.id == "p_mateo" })
        assertTrue(gaps.missingProofDocs.any { it.id == "p_renzy" })
    }
}
