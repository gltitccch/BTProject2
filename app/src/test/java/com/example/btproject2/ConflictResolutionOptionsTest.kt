package com.example.btproject2

import com.example.btproject2.engine.ConflictScanner
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying that the Universal Rule-Based Conflict & Resolution Data Engine
 * dynamically generates 3 distinct, non-hardcoded resolution options for every conflict scenario,
 * and that marking a parent as Adoptive legally resolves biological age gap errors under RA 8552.
 */
class ConflictResolutionOptionsTest {

    private val scanner = ConflictScanner()

    @Test
    fun `parent child age gap generates 3 dynamic options including legal adoption when RA 11642 eligible`() {
        // Mariana (b. 1987) is married to Camila's biological father Carlos (b. 1974),
        // making her a step-mother eligible for the RA 11642 Sec. 21(a) 16-year gap waiver.
        val carlos = Person(
            id = "p_carlos",
            firstName = "Carlos",
            lastName = "Bugarin",
            gender = "Male",
            birthDate = "1974-03-10",
            spouseId = "p_mariana",
            maritalStatus = "Married"
        )
        val mariana = Person(
            id = "p_mariana",
            firstName = "Mariana",
            lastName = "Bugarin",
            gender = "Female",
            birthDate = "1987-05-12",
            spouseId = "p_carlos",
            maritalStatus = "Married"
        )
        val camila = Person(
            id = "p_camila",
            firstName = "Camila",
            lastName = "Bugarin",
            gender = "Female",
            birthDate = "1998-09-20",
            fatherId = "p_carlos",
            motherId = "p_mariana"
        )

        val conflicts = scanner.scanAll(listOf(carlos, mariana, camila))
        val conflict = conflicts.first { it.type == "invalid_parent_child" && it.field == "motherId" }
        assertEquals("p_mariana", conflict.relatedPersonId)

        // Verify that 3 dynamic options are generated (Unlink, Mark as Legal Adoption, Edit Profile)
        assertEquals(3, conflict.options.size)

        val unlinkOpt = conflict.options.find { it.actionType == ConflictScanner.ResolutionActionType.UNLINK }
        val adoptiveOpt = conflict.options.find { it.actionType == ConflictScanner.ResolutionActionType.SET_ADOPTIVE }
        val editOpt = conflict.options.find { it.actionType == ConflictScanner.ResolutionActionType.EDIT_PROFILE }

        assertTrue("Should include safe unlink option", unlinkOpt != null)
        assertTrue("Should include legal adoption option", adoptiveOpt != null)
        assertTrue("Should include edit profile option", editOpt != null)

        assertEquals("motherRelationshipType", adoptiveOpt?.targetField)
        assertEquals("Adoptive", adoptiveOpt?.targetValue)
        assertTrue("Option tag should indicate legal adoption", adoptiveOpt?.tag?.contains("Adoption") == true)

        // Non-step-parent 11-year gap must NOT illegally suggest SET_ADOPTIVE under RA 11642 Sec. 21(a)
        val unmarriedMariana = mariana.copy(spouseId = null, maritalStatus = "Single")
        val camilaNoDad = camila.copy(fatherId = null)
        val nonStepConflict = scanner.scanAll(listOf(unmarriedMariana, camilaNoDad)).first()
        assertFalse(
            "Non-step-parent 11-yr gap must not offer illegal SET_ADOPTIVE option",
            nonStepConflict.options.any { it.actionType == ConflictScanner.ResolutionActionType.SET_ADOPTIVE }
        )
    }

    @Test
    fun `setting adoptive relationship type bypasses biological gestation limit under RA 11642 step-parent waiver`() {
        val carlos = Person(
            id = "p_carlos",
            firstName = "Carlos",
            lastName = "Bugarin",
            gender = "Male",
            birthDate = "1974-03-10",
            spouseId = "p_mariana",
            maritalStatus = "Married"
        )
        val mariana = Person(
            id = "p_mariana",
            firstName = "Mariana",
            lastName = "Bugarin",
            gender = "Female",
            birthDate = "1987-05-12",
            spouseId = "p_carlos",
            maritalStatus = "Married"
        )
        // Biological child with 11 year age gap -> fails biological validation
        val bioCamila = Person(
            id = "p_camila",
            firstName = "Camila",
            lastName = "Bugarin",
            gender = "Female",
            birthDate = "1998-09-20",
            fatherId = "p_carlos",
            motherId = "p_mariana",
            motherRelationshipType = "Biological"
        )

        val bioCheck = FamilyLinkValidator.validateParentChild(
            parent = mariana,
            child = bioCamila,
            role = "mother",
            allPersons = listOf(carlos, mariana, bioCamila)
        )
        assertFalse("Biological 11-yr gap must fail biological validation", bioCheck.isValid)
        assertTrue(bioCheck.errors.any { it.title.contains("Biologically Impossible Age Gap") })

        // Adopted step-daughter with 11 year gap -> passes under RA 11642 Sec. 21(a) step-parent waiver
        val adoptedCamila = bioCamila.copy(motherRelationshipType = "Adoptive")
        val adoptedCheck = FamilyLinkValidator.validateParentChild(
            parent = mariana,
            child = adoptedCamila,
            role = "mother",
            allPersons = listOf(carlos, mariana, adoptedCamila)
        )
        assertTrue("Adoptive step-daughter must be exempt from 16-yr gap under RA 11642 Sec. 21(a)", adoptedCheck.isValid)

        // Non-step-parent 11-year adoptive gap -> MUST FAIL under RA 11642 Sec. 21(a)
        val nonStepMariana = mariana.copy(spouseId = null, maritalStatus = "Single")
        val nonStepCamila = adoptedCamila.copy(fatherId = null)
        val nonStepCheck = FamilyLinkValidator.validateParentChild(
            parent = nonStepMariana,
            child = nonStepCamila,
            role = "mother",
            allPersons = listOf(nonStepMariana, nonStepCamila)
        )
        assertFalse("Non-step-parent 11-yr gap must be blocked under RA 11642 Sec. 21(a)", nonStepCheck.isValid)
    }

    @Test
    fun `broken father link generates safe clean and pick from tree options`() {
        val person = Person(
            id = "p_juan",
            firstName = "Juan",
            lastName = "Bugarin",
            gender = "Male",
            fatherId = "deleted_parent_123"
        )

        val conflicts = scanner.scanAll(listOf(person))
        val conflict = conflicts.first { it.field == "fatherId" }

        assertEquals(3, conflict.options.size)
        assertTrue(conflict.options.any { it.actionType == ConflictScanner.ResolutionActionType.UNLINK })
        assertTrue(conflict.options.any { it.actionType == ConflictScanner.ResolutionActionType.EDIT_PROFILE })
    }

    @Test
    fun `non-reciprocal marriage generates reciprocate and unlink options`() {
        val clara = Person(
            id = "p_clara",
            firstName = "Clara",
            lastName = "Bugarin",
            gender = "Female",
            spouseId = "p_mateo"
        )
        val mateo = Person(
            id = "p_mateo",
            firstName = "Mateo",
            lastName = "Bugarin",
            gender = "Male",
            spouseId = null
        )

        val conflicts = scanner.scanAll(listOf(clara, mateo))
        val conflict = conflicts.first { it.type == "non_reciprocal" }

        assertEquals(3, conflict.options.size)
        val reciprocateOpt = conflict.options.find { it.actionType == ConflictScanner.ResolutionActionType.RECIPROCATE_MARRIAGE }
        assertTrue("Should include reciprocate marriage option", reciprocateOpt != null)
        assertEquals("p_mateo", reciprocateOpt?.targetValue)
    }

    @Test
    fun `status mismatch generates civil status synchronization options`() {
        val person = Person(
            id = "p_carlos",
            firstName = "Carlos",
            lastName = "Bugarin",
            gender = "Male",
            maritalStatus = "Married",
            spouseId = null
        )

        val conflicts = scanner.scanAll(listOf(person))
        val conflict = conflicts.first { it.type == "status_mismatch" }

        assertEquals(3, conflict.options.size)
        val syncOpt = conflict.options.find { it.actionType == ConflictScanner.ResolutionActionType.SYNC_STATUS }
        assertTrue("Should include sync status option", syncOpt != null)
        assertEquals("Single", syncOpt?.targetValue)
    }
}
