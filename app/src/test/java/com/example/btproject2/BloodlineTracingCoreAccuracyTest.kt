package com.example.btproject2

import com.example.btproject2.engine.BloodlineFlowGraphBuilder
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.engine.MarriageValidationEngine
import com.example.btproject2.engine.MergeBridgeValidator
import com.example.btproject2.engine.MergeSimulationEngine
import com.example.btproject2.engine.RelationshipClassifier
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Phase 3 Verification Suite:
 * - Downward trace directedGender & Mother -> Son accuracy
 * - Adoptive Sibling (Art. 38(7) & 38(8)) checked BEFORE Step-Sibling, and Half-Sibling BEFORE Adoptive
 * - Former/late spouse whose union ended BEFORE child's birth is NOT labeled Stepparent / Stepchild
 * - BloodlineFlowGraphBuilder branch role label reflects Half-Sister / Half-Brother accurately
 * - RelationshipClassifier ordinal formatting ("21st Degree")
 * - Pre-1800 year extraction, leap-year birthday MONTH/DAY_OF_MONTH accuracy, year-only date compare
 * - Vital sanity in validatePersonComprehensive (future dates, death < birth, living age > 130)
 * - Option A 3-tier paternal posthumous rule (<=300 ok, 301..450 soft warn, >450 or > dYear+1 hard block)
 * - MergeBridgeValidator half-sibling age gap (>35 yrs) warning vs maternal hard block
 * - MergeSimulationEngine non-destructive sibling bridge preserving differing distinct parent IDs
 */
class BloodlineTracingCoreAccuracyTest {

    @Test
    fun `downward trace Mother to Son resolves male descendant role`() {
        val mother = Person(
            id = "mom",
            firstName = "Elena",
            lastName = "Reyes",
            gender = "Female",
            birthDate = "1970-03-15"
        )
        val son = Person(
            id = "son",
            firstName = "Mateo",
            lastName = "Reyes",
            gender = "Male",
            birthDate = "1998-07-20",
            motherId = "mom"
        )

        val tracer = BloodlineTracer()
        val result = tracer.trace("mom", "son", mapOf(mother.id to mother, son.id to son))

        assertTrue(result.isRelated)
        assertTrue(
            "Expected downward Son/Parent-Child relation, got: ${result.relationshipType}",
            result.relationshipType.contains("Son", ignoreCase = true) ||
                result.relationshipType.contains("Parent / Child", ignoreCase = true)
        )
        assertEquals(1, result.degreeOfConsanguinity)
    }

    @Test
    fun `adoptive sibling triggers Art 38(7) and 38(8) before step-sibling, and half beats adoptive`() {
        val father = Person(id = "f", firstName = "Roberto", lastName = "Cruz", gender = "Male", spouseId = "m")
        val mother = Person(id = "m", firstName = "Clara", lastName = "Cruz", gender = "Female", spouseId = "f")
        val bioChild = Person(
            id = "c_bio",
            firstName = "Marco",
            lastName = "Cruz",
            gender = "Male",
            fatherId = "f",
            motherId = "m",
            fatherRelationshipType = "Biological",
            motherRelationshipType = "Biological"
        )
        val adoptiveChild = Person(
            id = "c_adopt",
            firstName = "Nina",
            lastName = "Cruz",
            gender = "Female",
            fatherId = "f",
            motherId = "m",
            fatherRelationshipType = "Adoptive",
            motherRelationshipType = "Adoptive"
        )
        val halfSibling = Person(
            id = "c_half",
            firstName = "Carlo",
            lastName = "Cruz",
            gender = "Male",
            fatherId = "f",
            fatherRelationshipType = "Biological"
        )

        val map = listOf(father, mother, bioChild, adoptiveChild, halfSibling).associateBy { it.id }

        assertEquals(
            KinshipTitleHelper.SiblingCategory.ADOPTIVE_SIBLING,
            KinshipTitleHelper.classifySibling(bioChild, adoptiveChild, map)
        )
        assertEquals(
            KinshipTitleHelper.SiblingCategory.HALF_SIBLING,
            KinshipTitleHelper.classifySibling(bioChild, halfSibling, map)
        )

        val traceAdopt = BloodlineTracer().trace("c_bio", "c_adopt", map)
        assertTrue(traceAdopt.isMarriageProhibited)
        assertTrue(
            "Expected Art. 38(7) or 38(8) citation for adoptive siblings, got: ${traceAdopt.legalArticle}",
            traceAdopt.legalArticle.contains("38(7)") || traceAdopt.legalArticle.contains("38 (7)") ||
                traceAdopt.legalArticle.contains("38(8)") || traceAdopt.legalArticle.contains("38 (8)")
        )
    }

    @Test
    fun `former spouse whose union ended before child birth is not labeled stepmother`() {
        val father = Person(
            id = "f",
            firstName = "Tomas",
            lastName = "Diaz",
            gender = "Male",
            birthDate = "1965-01-01",
            spouseId = "m_current",
            maritalStatus = "Married",
            formerSpouseIds = listOf("m_ex"),
            marriageRecords = listOf(
                MarriageRecord(spouseId = "m_ex", status = "Annulled", startDate = "1988-05-01", endDate = "1992-06-01"),
                MarriageRecord(spouseId = "m_current", status = "Active", startDate = "1995-02-14")
            )
        )
        val exWife = Person(
            id = "m_ex",
            firstName = "Rina",
            lastName = "Lopez",
            gender = "Female",
            birthDate = "1967-04-12",
            maritalStatus = "Annulled",
            formerSpouseIds = listOf("f")
        )
        val currentWife = Person(
            id = "m_current",
            firstName = "Alma",
            lastName = "Diaz",
            gender = "Female",
            birthDate = "1972-09-10",
            spouseId = "f",
            maritalStatus = "Married"
        )
        val childOfCurrentWife = Person(
            id = "child",
            firstName = "Paolo",
            lastName = "Diaz",
            gender = "Male",
            birthDate = "1996-08-20",
            fatherId = "f",
            motherId = "m_current"
        )

        val all = listOf(father, exWife, currentWife, childOfCurrentWife)
        val stepGroup = KinshipTitleHelper.getStepFamilyForPerson(childOfCurrentWife, all)
        assertFalse(
            "Ex-wife whose marriage ended 4 years before Paolo was born must NOT be his stepmother",
            stepGroup.stepParents.any { it.id == "m_ex" }
        )
        val title = KinshipTitleHelper.resolveTitle(exWife, childOfCurrentWife, all)
        assertFalse(
            "Ex-wife must not receive STEPMOTHER title, got: $title",
            title.contains("STEP", ignoreCase = true)
        )
    }

    @Test
    fun `flow graph node branch label differentiates half sibling from full sibling`() {
        val father = Person(id = "f", firstName = "Luis", lastName = "Go", gender = "Male")
        val momA = Person(id = "ma", firstName = "Ana", lastName = "Go", gender = "Female")
        val momB = Person(id = "mb", firstName = "Bea", lastName = "Tan", gender = "Female")
        val sibA = Person(id = "sa", firstName = "Mark", lastName = "Go", gender = "Male", fatherId = "f", motherId = "ma")
        val sibB = Person(id = "sb", firstName = "Mia", lastName = "Tan", gender = "Female", fatherId = "f", motherId = "mb")
        val niece = Person(id = "n1", firstName = "Lea", lastName = "Tan", gender = "Female", motherId = "sb")

        val map = listOf(father, momA, momB, sibA, sibB, niece).associateBy { it.id }
        val directTrace = BloodlineTracer().trace("sa", "sb", map)
        val directGraph = BloodlineFlowGraphBuilder.build(directTrace, map)
        val directB = (directGraph.primaryNodes + directGraph.contextNodes).firstOrNull { it.id == "sb" }
        assertTrue(
            "Expected direct half-sister kinship label, got: ${directB?.kinshipToA}",
            directB?.kinshipToA?.contains("Half", ignoreCase = true) == true
        )

        val nieceTrace = BloodlineTracer().trace("sa", "n1", map)
        val nieceGraph = BloodlineFlowGraphBuilder.build(nieceTrace, map)
        val branchHalfSis = (nieceGraph.primaryNodes + nieceGraph.contextNodes).firstOrNull { it.id == "sb" }
        assertTrue(
            "Expected Half-Sister roleLabel on intermediate half-sibling node, got: ${branchHalfSis?.roleLabel}",
            branchHalfSis?.roleLabel == "Half-Sister"
        )
    }

    @Test
    fun `relationship classifier formats 21st degree ordinal properly`() {
        val cls = RelationshipClassifier().classify(21, 0, isLineal = true)
        assertTrue("Expected '21st Degree', got: ${cls.label}", cls.label.contains("21st Degree"))
    }

    @Test
    fun `date helpers support pre-1800 years, leap-year MONTH DAY accuracy, and year-only equivalence`() {
        assertEquals(1750, FamilyLinkValidator.extractYear("c. 1750"))
        assertEquals(1789, FamilyLinkValidator.extractYear("1789-07-14"))
        assertEquals(0, FamilyLinkValidator.compareDatesChronologically("2020", "2020-06-15"))

        val ageBeforeLeap = FamilyLinkValidator.calculateAgeYears("1996-02-29", "2024-02-28")
        val ageOnLeap = FamilyLinkValidator.calculateAgeYears("1996-02-29", "2024-02-29")
        assertEquals(27, ageBeforeLeap)
        assertEquals(28, ageOnLeap)
    }

    @Test
    fun `vital sanity blocks future dates, death before birth, and living age over 130`() {
        val futureYear = Calendar.getInstance().get(Calendar.YEAR) + 2
        val validator = FamilyLinkValidator

        val futureBorn = Person(id = "p1", firstName = "Future", lastName = "Kid", birthDate = "$futureYear-01-01")
        assertFalse(validator.validatePersonComprehensive(futureBorn, listOf(futureBorn)).isValid)

        val deathBeforeBirth = Person(
            id = "p2",
            firstName = "Para",
            lastName = "Dox",
            birthDate = "1990-05-10",
            deathDate = "1985-01-01",
            isLiving = false
        )
        assertFalse(validator.validatePersonComprehensive(deathBeforeBirth, listOf(deathBeforeBirth)).isValid)

        val ancientLiving = Person(
            id = "p3",
            firstName = "Old",
            lastName = "Elder",
            birthDate = "1850-01-01",
            isLiving = true
        )
        assertFalse(validator.validatePersonComprehensive(ancientLiving, listOf(ancientLiving)).isValid)
    }

    @Test
    fun `option A 3-tier paternal posthumous rule warns 301-450d and hard blocks over 450d`() {
        val father = Person(
            id = "f_dead",
            firstName = "Pedro",
            lastName = "Reyes",
            gender = "Male",
            birthDate = "1960-01-01",
            deathDate = "1995-01-01",
            isLiving = false
        )
        val child250d = Person(id = "c1", firstName = "A", lastName = "Reyes", birthDate = "1995-09-08", fatherId = "f_dead")
        val child400d = Person(id = "c2", firstName = "B", lastName = "Reyes", birthDate = "1996-02-05", fatherId = "f_dead")
        val child600d = Person(id = "c3", firstName = "C", lastName = "Reyes", birthDate = "1996-08-23", fatherId = "f_dead")

        val res250 = FamilyLinkValidator.validateParentDeathChronology(father, child250d, "father")
        assertTrue(res250.isAllowed)
        assertFalse(res250.isPosthumousWarning)

        val res400 = FamilyLinkValidator.validateParentDeathChronology(father, child400d, "father")
        assertTrue(res400.isAllowed)
        assertTrue(res400.isPosthumousWarning)

        val res600 = FamilyLinkValidator.validateParentDeathChronology(father, child600d, "father")
        assertFalse("Born 600 days after father's death must be hard blocked", res600.isAllowed)

        val fatherYrOnly = father.copy(deathDate = "1995")
        val childYrNext = child250d.copy(birthDate = "1996")
        val childYrTooLate = child250d.copy(birthDate = "1997")
        val resYrNext = FamilyLinkValidator.validateParentDeathChronology(fatherYrOnly, childYrNext, "father")
        assertTrue(resYrNext.isAllowed)
        assertTrue(resYrNext.isPosthumousWarning)

        val resYrTooLate = FamilyLinkValidator.validateParentDeathChronology(fatherYrOnly, childYrTooLate, "father")
        assertFalse("Year-only child born > dYear + 1 must be hard blocked", resYrTooLate.isAllowed)
    }

    @Test
    fun `merge sibling over 35 years warns for paternal half siblings but blocks shared mother`() {
        val bridge = MergeBridgeValidator(MarriageValidationEngine())
        val momShared = Person(id = "m1", firstName = "Rosa", lastName = "Diaz", gender = "Female")
        val momOther = Person(id = "m2", firstName = "Celia", lastName = "Santos", gender = "Female")
        val bro1 = Person(id = "b1", firstName = "Jose", lastName = "Rizal", gender = "Male", birthDate = "1950-01-01", motherId = "m1")
        val sisHalf = Person(id = "s1", firstName = "Liza", lastName = "Santos", gender = "Female", birthDate = "1992-01-01", motherId = "m2")
        val sisFull = Person(id = "s2", firstName = "Ana", lastName = "Rizal", gender = "Female", birthDate = "1992-01-01", motherId = "m1")

        val halfMap = listOf(momShared, momOther, bro1, sisHalf).associateBy { it.id }
        val warnRes = bridge.validateSiblingBridge(bro1, sisHalf, halfMap)
        assertTrue("Different mothers >35y apart should warn, not block", warnRes.isAllowed)
        assertTrue(warnRes.isWarningOnly)

        val sameMomMap = listOf(momShared, bro1, sisFull).associateBy { it.id }
        val blockRes = bridge.validateSiblingBridge(bro1, sisFull, sameMomMap)
        assertFalse("Same mother >35y apart must be prohibited", blockRes.isAllowed)
    }

    @Test
    fun `merge simulation preserves distinct non-shared half-sibling mother when bridging differing parent sets`() {
        val father1 = Person(id = "f1", firstName = "Ramon", lastName = "Uy", gender = "Male", birthDate = "1955-01-01")
        val mother1 = Person(id = "m1", firstName = "Lourdes", lastName = "Uy", gender = "Female", birthDate = "1958-01-01")
        val sibA = Person(id = "sa", firstName = "Ken", lastName = "Uy", gender = "Male", birthDate = "1982-05-10", fatherId = "f1", motherId = "m1")

        val father2 = Person(id = "f2", firstName = "Ramon", lastName = "Uy", gender = "Male", birthDate = "1955-01-01")
        val mother2 = Person(id = "m2", firstName = "Grace", lastName = "Lim", gender = "Female", birthDate = "1965-03-04")
        val sibB = Person(id = "sb", firstName = "Mia", lastName = "Lim", gender = "Female", birthDate = "1988-09-12", fatherId = "f2", motherId = "m2")

        val sim = MergeSimulationEngine().simulate(
            tree1Members = listOf(father1, mother1, sibA),
            tree2Members = listOf(father2, mother2, sibB),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE,
                personAId = "sa",
                personBId = "sb"
            )
        )

        val mergedA = sim.simulatedMembers.first { it.firstName == "Ken" }
        val mergedB = sim.simulatedMembers.first { it.firstName == "Mia" }
        assertTrue(
            "Siblings bridged with differing parents must end up sharing a primary parent",
            !mergedA.fatherId.isNullOrBlank() && mergedA.fatherId == mergedB.fatherId
        )
        assertTrue(
            "Distinct half-sibling mothers must remain preserved rather than wiped",
            !mergedA.motherId.isNullOrBlank() && !mergedB.motherId.isNullOrBlank() && mergedA.motherId != mergedB.motherId
        )
    }
}
