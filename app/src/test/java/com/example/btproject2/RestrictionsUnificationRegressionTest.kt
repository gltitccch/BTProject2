package com.example.btproject2

import com.example.btproject2.engine.BloodlineFlowGraphBuilder
import com.example.btproject2.engine.BloodlineStateEngine
import com.example.btproject2.engine.BloodlineStorybookBuilder
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.ConflictScanner
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.FlowEdgeKind
import com.example.btproject2.engine.FlowNodeRole
import com.example.btproject2.engine.MarriageValidationEngine
import com.example.btproject2.engine.MemberLinkingEligibilityEngine
import com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole
import com.example.btproject2.engine.StorybookChapterKind
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.example.btproject2.utils.PasswordSecurityPolicy
import com.example.btproject2.utils.RegistrationValidator
import com.example.btproject2.utils.SpouseValidationMessageHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end regression tests for the Global Restrictions, Bloodline Tracer & Plain-English
 * Legal Unification across Phases 1–7.
 */
class RestrictionsUnificationRegressionTest {

    private val tracer = BloodlineTracer()

    @Test
    fun `1_activeSpousesVsWidowedVsAnnulled_reportsAccurateMarriageStatusAndProhibition`() {
        val gabriel = Person(
            id = "gab", firstName = "Gabriel", lastName = "Cremen",
            gender = "Male", birthDate = "1980-05-10", spouseId = "car", maritalStatus = "Married"
        )
        val caryl = Person(
            id = "car", firstName = "Caryl Louise", lastName = "Cremen",
            gender = "Female", birthDate = "1982-08-14", spouseId = "gab", maritalStatus = "Married"
        )
        val activeRes = tracer.trace("gab", "car", mapOf("gab" to gabriel, "car" to caryl))
        assertTrue(activeRes.isMarriageProhibited)
        assertEquals("Active Legal Marriage", activeRes.legalStatus)
        assertFalse(activeRes.legalDescription.contains("void ab initio", ignoreCase = true))

        // Widowed prior marriage (late spouse) should NOT block as active marriage
        val lateCaryl = caryl.copy(isLiving = false, deathDate = "2020-02-01")
        val widGab = gabriel.copy(spouseId = null, formerSpouseIds = listOf("car"), maritalStatus = "Widowed")
        val widowedRes = tracer.trace("gab", "car", mapOf("gab" to widGab, "car" to lateCaryl))
        assertFalse(widowedRes.isMarriageProhibited)
        assertEquals("Widowed Marriage Record", widowedRes.legalStatus)

        // Annulled prior marriage clears marriage bar cleanly
        val annGab = gabriel.copy(
            spouseId = null,
            formerSpouseIds = listOf("car"),
            maritalStatus = "Annulled",
            marriageRecords = listOf(MarriageRecord(spouseId = "car", startDate = "2008-01-01", status = "Annulled"))
        )
        val annCar = caryl.copy(spouseId = null, formerSpouseIds = listOf("gab"), maritalStatus = "Annulled")
        val annulledRes = tracer.trace("gab", "car", mapOf("gab" to annGab, "car" to annCar))
        assertFalse(annulledRes.isMarriageProhibited)
        assertEquals("Prior Marriage Record (Annulled)", annulledRes.legalStatus)
    }

    @Test
    fun `2_flowGraphBuilder_marriedCoupleAndInLaw_neverHijackedByUnmarriedCoParents`() {
        val joshua = Person(
            id = "josh", firstName = "Joshua", lastName = "Santos",
            gender = "Male", birthDate = "1955-01-01"
        )
        val gabriel = Person(
            id = "gab", firstName = "Gabriel", lastName = "Cremen",
            gender = "Male", birthDate = "1980-05-10", spouseId = "car", maritalStatus = "Married"
        )
        val caryl = Person(
            id = "car", firstName = "Caryl Louise", lastName = "Cremen",
            gender = "Female", birthDate = "1982-08-14", fatherId = "josh", spouseId = "gab", maritalStatus = "Married"
        )
        val toby = Person(
            id = "toby", firstName = "Anne Toby", lastName = "Cremen",
            gender = "Female", birthDate = "2010-03-12", fatherId = "gab", motherId = "car"
        )
        val mark = Person(
            id = "mark", firstName = "Mark", lastName = "Cremen",
            gender = "Male", birthDate = "2012-07-19", fatherId = "gab", motherId = "car"
        )
        val map = listOf(joshua, gabriel, caryl, toby, mark).associateBy { it.id }

        // Spouse trace: direct MARRIAGE_BRIDGE between Gabriel and Caryl, children dimmed as CONTEXT_NEIGHBOR
        val spouseTrace = tracer.trace("gab", "car", map)
        val spouseGraph = BloodlineFlowGraphBuilder.build(spouseTrace, map)
        assertTrue(spouseGraph.edges.any { it.kind == FlowEdgeKind.MARRIAGE_BRIDGE })
        val spouseAllNodes = spouseGraph.primaryNodes + spouseGraph.contextNodes
        assertTrue(spouseAllNodes.none { it.fullName.contains("No Wedding Ring", ignoreCase = true) })
        val childNode = spouseGraph.contextNodes.firstOrNull { it.id == "toby" }
        assertNotNull(childNode)
        assertEquals(FlowNodeRole.CONTEXT_NEIGHBOR, childNode!!.role)

        // Father-in-law <-> Son-in-law trace: Joshua <-> Gabriel traverses through Caryl, NOT hijacked via Toby
        val inLawTrace = tracer.trace("josh", "gab", map)
        val inLawGraph = BloodlineFlowGraphBuilder.build(inLawTrace, map)
        assertTrue((inLawGraph.primaryNodes + inLawGraph.contextNodes).any { it.id == "car" })
        assertFalse(inLawGraph.edges.any { it.kind == FlowEdgeKind.LEGACY_NON_BLOOD })
    }

    @Test
    fun `3_storybook_unmarriedChildWithInLaws_keepsMarriageSpouseNull`() {
        val dad = Person(id = "dad", firstName = "Carlos", lastName = "Reyes", gender = "Male", birthDate = "1960-01-01", spouseId = "mom", maritalStatus = "Married")
        val mom = Person(id = "mom", firstName = "Elena", lastName = "Reyes", gender = "Female", birthDate = "1962-01-01", spouseId = "dad", maritalStatus = "Married")
        val aunt = Person(id = "aunt", firstName = "Patricia", lastName = "Moore", gender = "Female", birthDate = "1965-01-01", spouseId = "uncle", maritalStatus = "Married")
        val uncle = Person(id = "uncle", firstName = "Victor", lastName = "Reyes", gender = "Male", birthDate = "1963-01-01", spouseId = "aunt", maritalStatus = "Married")
        val oliver = Person(id = "oliver", firstName = "Oliver", lastName = "Reyes", gender = "Male", birthDate = "2020-01-01", fatherId = "dad", motherId = "mom", maritalStatus = "Single")

        // Give dad and uncle a shared parent so Patricia is Oliver's in-law (non-bloodline)
        val gp = Person(id = "gp", firstName = "Lolo", lastName = "Reyes", gender = "Male", birthDate = "1935-01-01")
        val map = listOf(
            gp,
            dad.copy(fatherId = "gp"),
            mom,
            uncle.copy(fatherId = "gp"),
            aunt,
            oliver
        ).associateBy { it.id }

        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(map)
        val scan = BloodlineStateEngine.scanWholeBloodlineBatched("oliver", snap)
        val book = BloodlineStorybookBuilder.build(scan, map)
        val marriageSpec = book.chapters.first { it.kind == StorybookChapterKind.MARRIAGE }.diagramSpec
        assertNull("Unmarried child must never receive a non-spouse in-law as marriageSpouse", marriageSpec.marriageSpouse)
    }

    @Test
    fun `4_fifthDegreeDirectLineal_isProhibitedUnderArticle37_andAnnulmentClearsInLawBar`() {
        // 5-generation chain (5th degree lineal)
        val g1 = Person(id = "g1", firstName = "Ada", lastName = "Luna", gender = "Female", birthDate = "1850-01-01")
        val g2 = Person(id = "g2", firstName = "Beto", lastName = "Luna", gender = "Male", birthDate = "1880-01-01", motherId = "g1")
        val g3 = Person(id = "g3", firstName = "Cara", lastName = "Luna", gender = "Female", birthDate = "1910-01-01", fatherId = "g2")
        val g4 = Person(id = "g4", firstName = "Dante", lastName = "Luna", gender = "Male", birthDate = "1940-01-01", motherId = "g3")
        val g5 = Person(id = "g5", firstName = "Eli", lastName = "Luna", gender = "Male", birthDate = "1970-01-01", fatherId = "g4")
        val g6 = Person(id = "g6", firstName = "Fay", lastName = "Luna", gender = "Male", birthDate = "2000-01-01", fatherId = "g5")
        val map = listOf(g1, g2, g3, g4, g5, g6).associateBy { it.id }

        val lineal5 = tracer.trace("g1", "g6", map)
        assertEquals(5, lineal5.degreeOfConsanguinity)
        assertTrue(lineal5.isMarriageProhibited)
        assertTrue(lineal5.legalArticle.contains("37"))

        // Annulled former spouse's parent clears Art. 38(3) parent-in-law bar
        val parentInLaw = Person(id = "pil", firstName = "Joshua", lastName = "Santos", gender = "Male", birthDate = "1955-01-01")
        val exSpouse = Person(
            id = "ex", firstName = "Mina", lastName = "Santos",
            gender = "Female", birthDate = "1982-01-01", fatherId = "pil",
            formerSpouseIds = listOf("son"), maritalStatus = "Annulled",
            marriageRecords = listOf(MarriageRecord(spouseId = "son", startDate = "2005-01-01", status = "Annulled"))
        )
        val exSon = Person(
            id = "son", firstName = "Leo", lastName = "Cruz",
            gender = "Male", birthDate = "1980-01-01",
            formerSpouseIds = listOf("ex"), maritalStatus = "Annulled",
            marriageRecords = listOf(MarriageRecord(spouseId = "ex", startDate = "2005-01-01", status = "Annulled"))
        )
        val mve = MarriageValidationEngine()
        val annulledInLaw = mve.validateSpouseConnection("pil", "son", mapOf("pil" to parentInLaw, "ex" to exSpouse, "son" to exSon))
        // Annulment removes Art. 38(3) affinity block (gender check aside)
        assertFalse(annulledInLaw.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.AFFINITY_IN_LAW))
    }

    @Test
    fun `5_dualAdoption4Parent_legalSeparationOwnSpouse_andWeddingDateUnderageBlame`() {
        val bioDad = Person(id = "bd", firstName = "Juan", lastName = "Cruz", gender = "Male", birthDate = "1970-01-01")
        val bioMom = Person(id = "bm", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1972-01-01")
        val adoptiveMom = Person(id = "am", firstName = "Rosa", lastName = "Diaz", gender = "Female", birthDate = "1974-01-01")
        val child = Person(
            id = "ch", firstName = "Maya", lastName = "Cruz",
            gender = "Female", birthDate = "2005-01-01",
            fatherId = "bd", motherId = "bm"
        )
        val adoptValid = FamilyLinkValidator.validateParentChild(
            parent = adoptiveMom,
            child = child,
            role = "mother",
            allPersons = listOf(bioDad, bioMom, adoptiveMom, child),
            incomingRelationshipType = "Adoptive"
        )
        assertTrue("Dual legal adoption must allow adding adoptive mother alongside 2 birth parents", adoptValid.isValid)

        // Legal Separation: own spouse MUST stay eligible in picker while 3rd party stays restricted
        val sepH = Person(id = "sh", firstName = "Marco", lastName = "Tan", gender = "Male", birthDate = "1985-01-01", spouseId = "sw", maritalStatus = "Separated")
        val sepW = Person(id = "sw", firstName = "Liza", lastName = "Tan", gender = "Female", birthDate = "1987-01-01", spouseId = "sh", maritalStatus = "Separated")
        val otherF = Person(id = "of", firstName = "Nina", lastName = "Reyes", gender = "Female", birthDate = "1989-01-01", maritalStatus = "Single")
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = sepH,
            allMembers = listOf(sepH, sepW, otherF),
            currentSelectedId = "sw"
        )
        assertTrue("Own legally separated spouse must remain eligible", partition.eligible.any { it.person.id == "sw" })
        assertTrue("Third party must remain blocked under Art. 63(1)", partition.restricted.any { it.person.id == "of" })

        // Wedding-date underage: personA was 16 on 2006 wedding date while personB was 20; helper must name personA, never personB
        val partnerA = Person(id = "pa", firstName = "Clara", lastName = "Reyes", gender = "Female", birthDate = "1990-01-01", marriageDate = "2006-06-01")
        val partnerB = Person(id = "pb", firstName = "Miguel", lastName = "Santos", gender = "Male", birthDate = "1986-01-01", marriageDate = "2006-06-01")
        val res = MarriageValidationEngine().validateSpouseConnection("pa", "pb", mapOf("pa" to partnerA, "pb" to partnerB))
        assertFalse(res.isAllowed)
        val formatted = SpouseValidationMessageHelper.formatErrorMessage(partnerA, partnerB, res)
        assertTrue("Must blame underage partner Clara Reyes: $formatted", formatted.contains("Clara Reyes"))
        assertFalse("Must not blame adult partner Miguel Santos as underage: $formatted", formatted.contains("Miguel Santos does not meet the minimum age"))
    }

    @Test
    fun `6_passwordSpaceRejection_andConflictScannerTrueReason`() {
        val spacePassword = PasswordSecurityPolicy.evaluate("KinTrace 2026")
        assertFalse("Whitespace must not satisfy special symbol criterion", spacePassword.hasSpecialChar)
        assertTrue(RegistrationValidator.validatePassword(" KinTrace2026!") is RegistrationValidator.FieldResult.Invalid)

        val minorSpouseA = Person(id = "m1", firstName = "Ana", lastName = "Cruz", gender = "Female", birthDate = "2012-01-01", spouseId = "m2", maritalStatus = "Married")
        val adultSpouseB = Person(id = "m2", firstName = "Luis", lastName = "Gomez", gender = "Male", birthDate = "1995-01-01", spouseId = "m1", maritalStatus = "Married")
        val conflicts = ConflictScanner().scanAll(listOf(minorSpouseA, adultSpouseB))
        val spouseConflict = conflicts.firstOrNull { it.type == "prohibited_spouse" }
        assertNotNull(spouseConflict)
        assertFalse(
            "Unrelated underage marriage conflict must preserve true age reason rather than falsely claiming close blood relatives",
            spouseConflict!!.simpleExplanation.contains("close blood relatives", ignoreCase = true)
        )
    }
}
