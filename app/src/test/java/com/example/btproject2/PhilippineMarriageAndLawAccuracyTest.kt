package com.example.btproject2

import com.example.btproject2.engine.BloodRelationshipEngine
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.ConflictScanner
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.MarriageValidationEngine
import com.example.btproject2.engine.MergeBridgeValidator
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.example.btproject2.utils.HeritageMilestoneEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Phase 2 Verification Suite:
 * - Legal Separation (Family Code Art. 63(1)) does NOT dissolve marriage or allow remarriage
 * - Widowed, Annulled, and Divorced DO allow remarriage cleanly without erasing former spouses
 * - RA 11596 checks age >= 18 on actual wedding date (and blocks marriage before birth)
 * - Exact Philippine law article numbers (Art. 38(2), Art. 38(3), Art. 966, Art. 26(1), RA 11642 Sec. 21)
 * - HeritageMilestoneEngine never fires Wedding Anniversaries for deceased/ended marriages
 */
class PhilippineMarriageAndLawAccuracyTest {

    private val marriageEngine = MarriageValidationEngine(BloodRelationshipEngine())

    @Test
    fun `legal separation under Art 63(1) blocks remarriage in validation and merge bridge`() {
        val separatedHusband = Person(
            id = "h_sep",
            firstName = "Carlos",
            lastName = "Reyes",
            gender = "Male",
            birthDate = "1985-04-10",
            spouseId = "w_sep",
            maritalStatus = "Separated"
        )
        val separatedWife = Person(
            id = "w_sep",
            firstName = "Lorna",
            lastName = "Reyes",
            gender = "Female",
            birthDate = "1987-06-15",
            spouseId = "h_sep",
            maritalStatus = "Separated"
        )
        val newPartner = Person(
            id = "w_new",
            firstName = "Diana",
            lastName = "Santos",
            gender = "Female",
            birthDate = "1990-02-20",
            maritalStatus = "Single"
        )

        val map = mapOf(separatedHusband.id to separatedHusband, separatedWife.id to separatedWife, newPartner.id to newPartner)
        val result = marriageEngine.validateSpouseConnection("h_sep", "w_new", map)
        assertFalse("Legally separated person MUST NOT be permitted to remarry under Art. 63(1)", result.isAllowed)
        assertTrue(result.legalBasis.contains("63 (1)") || result.reason.contains("63(1)"))

        // MergeBridgeValidator must also block SPOUSAL_UNION for legally separated persons
        val bridgeResult = MergeBridgeValidator().validateSpousalUnion(
            personA = separatedHusband,
            personB = newPartner,
            combinedMap = map
        )
        assertFalse("Merge bridge must block remarriage under Legal Separation", bridgeResult.isAllowed)
    }

    @Test
    fun `widowed annulled and divorced members remain eligible for new spouse`() {
        val widower = Person(
            id = "w_1",
            firstName = "Miguel",
            lastName = "Santos",
            gender = "Male",
            birthDate = "1980-01-10",
            spouseId = "late_1",
            maritalStatus = "Widowed",
            marriageDate = "2002-05-05"
        )
        val lateSpouse = Person(
            id = "late_1",
            firstName = "Elena",
            lastName = "Santos",
            gender = "Female",
            birthDate = "1982-03-10",
            isLiving = false,
            deathDate = "2015-08-01",
            spouseId = "w_1",
            marriageDate = "2002-05-05"
        )
        val eligible = Person(
            id = "cand_1",
            firstName = "Clara",
            lastName = "Mendoza",
            gender = "Female",
            birthDate = "1986-09-12",
            maritalStatus = "Divorced"
        )

        val all = listOf(widower, lateSpouse, eligible)
        val picks = FamilyLinkValidator.getEligibleSpouses(widower, all)
        assertTrue("Widower must be able to pick eligible candidate even if prior marriageDate was 2002", picks.any { it.id == eligible.id })
    }

    @Test
    fun `RA 11596 enforces age 18 on wedding date even when spouse is older now`() {
        // Born 1990, now 36 yrs old, but wedding date 2006-06-01 makes groom only 16 at marriage!
        val groom = Person(
            id = "g1",
            firstName = "Paolo",
            lastName = "Garcia",
            gender = "Male",
            birthDate = "1990-01-15",
            marriageDate = "2006-06-01"
        )
        val bride = Person(
            id = "b1",
            firstName = "Nina",
            lastName = "Cruz",
            gender = "Female",
            birthDate = "1987-01-15",
            marriageDate = "2006-06-01"
        )

        val underageResult = marriageEngine.validateSpouseConnection("g1", "b1", mapOf("g1" to groom, "b1" to bride))
        assertFalse("Child marriage (age 16 at wedding date) must be blocked under RA 11596 & Art. 35(1)", underageResult.isAllowed)
        assertTrue(underageResult.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.MINIMUM_AGE))
        assertTrue(underageResult.legalBasis.contains("11596"))

        // Marriage date before birthdate must be rejected too
        val preBirth = groom.copy(marriageDate = "1988-05-01")
        val preBirthResult = marriageEngine.validateSpouseConnection("g1", "b1", mapOf("g1" to preBirth, "b1" to bride.copy(marriageDate = "1988-05-01")))
        assertFalse("Marriage date preceding birth date must be blocked", preBirthResult.isAllowed)
    }

    @Test
    fun `Philippine legal article citations and Art 26(1) conflict guard are accurate`() {
        // Step-parent marriage bar cites Article 38 (2)
        val bioDad = Person(id = "dad", firstName = "Luis", lastName = "Lim", gender = "Male", birthDate = "1960-01-01", spouseId = "stepMom", maritalStatus = "Married")
        val stepMom = Person(id = "stepMom", firstName = "Tessa", lastName = "Lim", gender = "Female", birthDate = "1968-01-01", spouseId = "dad", maritalStatus = "Married")
        val stepSon = Person(id = "son", firstName = "Mark", lastName = "Lim", gender = "Male", birthDate = "1988-01-01", fatherId = "dad")

        val stepRes = marriageEngine.validateSpouseConnection("stepMom", "son", mapOf(bioDad.id to bioDad, stepMom.id to stepMom, stepSon.id to stepSon))
        assertFalse(stepRes.isAllowed)
        assertTrue("Step-parent bar must cite Art. 38 (2): ${stepRes.legalBasis}", stepRes.legalBasis.contains("Article 38 (2)"))

        // Collateral degree counting cites Civil Code Art. 966
        val gParent = Person(id = "gp", firstName = "Jose", lastName = "Tan", gender = "Male", birthDate = "1940-01-01")
        val uncle = Person(id = "unc", firstName = "Ben", lastName = "Tan", gender = "Male", birthDate = "1965-01-01", fatherId = "gp")
        val sibDad = Person(id = "sd", firstName = "Mario", lastName = "Tan", gender = "Male", birthDate = "1967-01-01", fatherId = "gp")
        val nephew = Person(id = "nep", firstName = "Nico", lastName = "Tan", gender = "Male", birthDate = "1995-01-01", fatherId = "sd")
        val collResult = BloodRelationshipEngine().determineBloodRelationship(
            uncle.id,
            nephew.id,
            mapOf(gParent.id to gParent, uncle.id to uncle, sibDad.id to sibDad, nephew.id to nephew)
        )
        assertTrue("Collateral calculation must cite Art. 966: ${collResult.explanation}", collResult.explanation.contains("Art. 966"))

        // ConflictScanner never offers "Mark as Foreign Valid Marriage" on Art. 37/38 incestuous union (Art. 26(1))
        val badDad = Person(id = "bd", firstName = "Arthur", lastName = "Cruz", gender = "Male", birthDate = "1965-01-01", spouseId = "bdChild", maritalStatus = "Married")
        val badChild = Person(id = "bdChild", firstName = "Maya", lastName = "Cruz", gender = "Female", birthDate = "1992-01-01", fatherId = "bd", spouseId = "bd", maritalStatus = "Married")
        val conflicts = ConflictScanner().scanAll(listOf(badDad, badChild))
        val spouseConflicts = conflicts.filter { it.type == "prohibited_spouse" }
        assertTrue(spouseConflicts.isNotEmpty())
        assertFalse(
            "Incestuous marriage must NEVER offer annotate_foreign quick-fix under Art. 26(1)",
            spouseConflicts.any { c -> c.options.any { it.id == "annotate_foreign" } }
        )

        // BloodlineTracer active spouse label uses Arts. 35(4) & 41
        val traceMap = mapOf(bioDad.id to bioDad, stepMom.id to stepMom)
        val activeTrace = BloodlineTracer().trace(bioDad.id, stepMom.id, traceMap)
        assertTrue(activeTrace.legalArticle.contains("41"))
    }

    @Test
    fun `HeritageMilestoneEngine skips wedding anniversaries for deceased annulled or separated ex-spouses`() {
        val today = Calendar.getInstance().apply { set(2026, Calendar.JUNE, 18) }

        val pAnnulledA = Person(id = "a1", firstName = "Mateo", lastName = "Ong", gender = "Male", birthDate = "1985-01-01", spouseId = "a2", maritalStatus = "Annulled", marriageDate = "2010-06-18")
        val pAnnulledB = Person(id = "a2", firstName = "Rosa", lastName = "Go", gender = "Female", birthDate = "1987-01-01", spouseId = "a1", maritalStatus = "Annulled", marriageDate = "2010-06-18")

        val pLateWidow = Person(id = "b1", firstName = "Lina", lastName = "Paz", gender = "Female", birthDate = "1975-01-01", spouseId = "b2", maritalStatus = "Widowed", marriageDate = "2000-06-18")
        val pDeceased = Person(id = "b2", firstName = "Raul", lastName = "Paz", gender = "Male", birthDate = "1973-01-01", isLiving = false, deathDate = "2020-02-02", spouseId = "b1", maritalStatus = "Married", marriageDate = "2000-06-18")

        val pActiveA = Person(id = "c1", firstName = "Luis", lastName = "Sy", gender = "Male", birthDate = "1988-01-01", spouseId = "c2", maritalStatus = "Married", marriageDate = "2016-06-18")
        val pActiveB = Person(id = "c2", firstName = "Ana", lastName = "Sy", gender = "Female", birthDate = "1990-01-01", spouseId = "c1", maritalStatus = "Married", marriageDate = "2016-06-18")

        val milestones = HeritageMilestoneEngine.findMilestonesForDate(
            persons = listOf(pAnnulledA, pAnnulledB, pLateWidow, pDeceased, pActiveA, pActiveB),
            targetCal = today,
            allowQuestFallback = false
        )

        val weddings = milestones.filter { it.category == HeritageMilestoneEngine.MilestoneCategory.WEDDING }
        assertEquals("Only the active living Married union should trigger a Wedding Anniversary", 1, weddings.size)
        assertEquals("c1", weddings.first().personId)
    }

    @Test
    fun `MarriageRecord preserves separate per-spouse dates without bleeding across unions`() {
        val base = Person(id = "p1", firstName = "Juan", lastName = "Santos")
            .withUpdatedMarriageRecord(MarriageRecord(spouseId = "s1", startDate = "1998-04-12", endDate = "2014-09-01", status = "Widowed"))
            .withUpdatedMarriageRecord(MarriageRecord(spouseId = "s2", startDate = "2018-11-20", status = "Active"))

        assertEquals("1998-04-12", base.marriageRecordFor("s1")?.startDate)
        assertEquals("Widowed", base.marriageRecordFor("s1")?.status)
        assertEquals("2018-11-20", base.marriageRecordFor("s2")?.startDate)
        assertEquals("Active", base.marriageRecordFor("s2")?.status)
    }
}
