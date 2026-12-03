package com.example.btproject2

import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.models.VoiceCapsule
import com.example.btproject2.utils.CsvExporter
import com.example.btproject2.utils.ExportPrivacySanitizer
import com.example.btproject2.utils.GedcomExporter
import com.example.btproject2.utils.HeirloomPdfBookGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportEnginesTest {

    private fun sampleClan(): List<Person> {
        val father = Person(
            id = "p_father",
            firstName = "Jose",
            middleName = "Alvarez",
            lastName = "Bugarin",
            suffix = "Sr.",
            gender = "Male",
            birthDate = "1918-05-15",
            birthPlace = "Ilocos Norte",
            isLiving = false,
            deathDate = "1996-11-02",
            deathPlace = "Marikina City",
            spouseId = "p_wife2",
            formerSpouseIds = listOf("p_wife1"),
            maritalStatus = "Married",
            marriageDate = "1961-06-12",
            marriageRecords = listOf(
                MarriageRecord(spouseId = "p_wife1", startDate = "1941-04-10", endDate = "1958-02-01", status = "Divorced"),
                MarriageRecord(spouseId = "p_wife2", startDate = "1961-06-12", status = "Active")
            ),
            biography = "=".plus("Builder") + " of the ancestral home in Marikina who carefully preserved old baptismal certificates for generations across northern Luzon and Metro Manila so descendants could verify every lineage link accurately.",
            voiceCapsules = listOf(VoiceCapsule(id = "vc1", title = "Story"))
        )
        val wife1 = Person(
            id = "p_wife1",
            firstName = "Rosario",
            middleName = "Quinto",
            lastName = "Bugarin",
            maidenName = "Ramos",
            gender = "Female",
            birthDate = "1920-10-05",
            isLiving = false,
            deathDate = "1980-01-12",
            spouseId = "p_father"
        )
        val wife2 = Person(
            id = "p_wife2",
            firstName = "Carmen",
            middleName = "Valdez",
            lastName = "Dela Cruz",
            gender = "Female",
            birthDate = "1930-08-22",
            isLiving = false,
            deathDate = "2004-03-19",
            spouseId = "p_father"
        )
        val livingChild = Person(
            id = "p_child1",
            firstName = "Antonio",
            middleName = "Ramos",
            lastName = "Bugarin",
            gender = "Male",
            birthDate = "1948-02-10",
            birthPlace = "Quezon City",
            fatherId = "p_father",
            motherId = "p_wife1",
            adoptiveFatherId = "p_adopt_dad",
            isLiving = true,
            isPrivate = true,
            biography = "Private personal health note."
        )
        val unspecifiedMember = Person(
            id = "p_adopt_dad",
            firstName = "Alex",
            lastName = "Santos",
            gender = "",
            birthDate = "1940",
            isLiving = true
        )
        return listOf(father, wife1, wife2, livingChild, unspecifiedMember)
    }

    @Test
    fun gedcomDateConversion_formatsStandardGedcom551Dates() {
        assertEquals("18 MAR 1890", GedcomExporter.formatGedcomDate("1890-03-18"))
        assertEquals("JUN 1945", GedcomExporter.formatGedcomDate("1945-06"))
        assertEquals("1900", GedcomExporter.formatGedcomDate("1900"))
        assertEquals("18 MAR 1890", GedcomExporter.formatGedcomDate("03/18/1890"))
        assertEquals("18 MAR 1890", GedcomExporter.formatGedcomDate("March 18, 1890"))
        assertEquals("18 MAR 1890", GedcomExporter.formatGedcomDate("18 March 1890"))
        assertEquals("ABT 1890", GedcomExporter.formatGedcomDate("c. 1890"))
    }

    @Test
    fun gedcomOutput_omitsMarrTagForUnmarriedCoParentsAndStampsRealAppVersion() {
        val bioDad = Person(id = "u_dad", firstName = "Marco", lastName = "Reyes", gender = "Male", isLiving = false)
        val bioMom = Person(id = "u_mom", firstName = "Elena", lastName = "Cruz", gender = "Female", isLiving = false)
        val child = Person(
            id = "u_child",
            firstName = "Lia",
            lastName = "Reyes",
            gender = "Female",
            fatherId = "u_dad",
            motherId = "u_mom",
            isLiving = false
        )
        val ged = GedcomExporter.buildGedcom(listOf(bioDad, bioMom, child), treeName = "Reyes Tree")
        assertTrue(ged.contains("2 VERS ${BuildConfig.VERSION_NAME}"))
        assertTrue(ged.contains("0 @F1@ FAM"))
        assertTrue(ged.contains("1 HUSB @I_1_udad@"))
        assertTrue(ged.contains("1 WIFE @I_2_umom@"))
        assertTrue(ged.contains("1 CHIL @I_3_uchild@"))
        assertFalse("Unmarried biological co-parents must not emit 1 MARR", ged.contains("1 MARR"))
    }

    @Test
    fun gedcomOutput_includesSubmMaidenDivAdoptedGenderUnknownAndWrappedNotes() {
        val ged = GedcomExporter.buildGedcom(
            persons = sampleClan(),
            treeName = "Bugarin Family",
            fileName = "Bugarin_Lineage.ged",
            policy = ExportPrivacySanitizer.resolvePolicy(PrivacySettings(), isOwner = true, userProtectToggle = true)
        )
        assertTrue(ged.contains("1 SUBM @SUBM1@"))
        assertTrue(ged.contains("0 @SUBM1@ SUBM"))
        assertTrue(ged.contains("2 DATE 15 MAY 1918"))
        assertTrue(ged.contains("2 TYPE birth"))
        assertTrue(ged.contains("2 _MARNM Bugarin"))
        assertTrue(ged.contains("1 SEX U"))
        assertTrue(ged.contains("1 DIV"))
        assertTrue(ged.contains("2 PEDI adopted"))
        assertTrue(ged.contains("1 RESN privacy"))
        assertTrue(ged.contains("1 NOTE "))
        assertTrue(ged.contains("2 CONC "))
        assertFalse(ged.contains("10 FEB 1948")) // Redacted by Living Privacy
        assertTrue(ged.trimEnd().endsWith("0 TRLR"))
    }

    @Test
    fun csvOutput_neutralizesFormulasMasksLivingDatesAndIncludesRemarriages() {
        val policy = ExportPrivacySanitizer.resolvePolicy(PrivacySettings(), isOwner = true, userProtectToggle = true)
        val csv = CsvExporter.buildCsv(sampleClan(), treeId = "tree_bugarin", includeBiography = true, policy = policy)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("Voice Capsules Count"))
        assertTrue(csv.contains(",'=Builder")) // Formula injection guarded
        assertTrue(csv.contains("Divorced"))
        assertTrue(csv.contains("Protected (RA 10173)"))
        assertFalse(csv.contains("1948-02-10")) // Living birth date masked
        assertFalse(csv.contains("Private personal health note."))
    }

    @Test
    fun privacyPolicy_locksProtectionWhenNonOwnerAndOwnerEnabledPrivacy() {
        val ownerPolicy = ExportPrivacySanitizer.resolvePolicy(
            treePrivacy = PrivacySettings(hideBirthDates = true, hideLivingMembers = true),
            isOwner = true,
            userProtectToggle = false
        )
        assertFalse(ownerPolicy.lockedByOwner)

        val viewerPolicy = ExportPrivacySanitizer.resolvePolicy(
            treePrivacy = PrivacySettings(hideBirthDates = true, hideLivingMembers = false),
            isOwner = false,
            userProtectToggle = false
        )
        assertTrue(viewerPolicy.lockedByOwner)
        assertTrue(viewerPolicy.protectLiving)
        assertTrue(viewerPolicy.hideBirthDates)
    }

    @Test
    fun scopeFiltering_andFamilyUnits_preserveRemarriagesAndAdoptions() {
        val clan = sampleClan()
        val units = ExportPrivacySanitizer.buildFamilyUnits(clan)
        assertTrue(units.any { it.isRemarriage })
        assertTrue(units.any { u -> u.children.any { it.second } }) // Adoptive child flag present

        val branch = ExportPrivacySanitizer.filterByScope(clan, ExportPrivacySanitizer.ExportTreeScope.DIRECT_BRANCH, "p_child1")
        assertTrue(branch.any { it.id == "p_father" })
        assertTrue(branch.any { it.id == "p_wife1" })
        assertTrue(branch.any { it.id == "p_adopt_dad" })
    }

    @Test
    fun formatLifespan_neverChopsDeceasedDatesAndRespectsPrivacy() {
        val policy = ExportPrivacySanitizer.resolvePolicy(PrivacySettings(), isOwner = true, userProtectToggle = true)
        val clan = sampleClan()
        val father = clan.first { it.id == "p_father" }
        val child = clan.first { it.id == "p_child1" }
        assertEquals("1918 – 1996", ExportPrivacySanitizer.formatLifespan(father, policy))
        assertEquals("Protected", ExportPrivacySanitizer.formatLifespan(child, policy))
    }

    @Test
    fun surnameIndex_groupsSortedUppercaseSurnamesAndPageRanges() {
        val clan = sampleClan()
        val entries = HeirloomPdfBookGenerator.computeSurnameIndex(clan) { idx ->
            when (idx) {
                0 -> 4
                1 -> 5
                2 -> 5
                3 -> 6
                else -> 6
            }
        }
        val bugarin = entries.first { it.surname == "BUGARIN" }
        assertEquals(2, bugarin.count)
        assertEquals("pp. 4, 6", bugarin.pagesLabel)

        val ramos = entries.first { it.surname == "RAMOS" }
        assertEquals(1, ramos.count)
        assertEquals("p. 5", ramos.pagesLabel)
    }
}
