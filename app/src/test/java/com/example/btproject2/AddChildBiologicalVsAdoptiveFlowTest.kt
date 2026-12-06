package com.example.btproject2

import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_ADOPTIVE
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CoParentChoice
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddChildBiologicalVsAdoptiveFlowTest {

    private val junnie = Person(
        id = "junnie_1",
        firstName = "Junnie",
        middleName = "C.",
        lastName = "Ojeda",
        gender = "Male",
        birthDate = "1985-04-12",
        maritalStatus = "Single"
    )

    private val clara = Person(
        id = "clara_1",
        firstName = "Clara",
        lastName = "Ojeda",
        gender = "Female",
        birthDate = "1987-09-20",
        spouseId = "junnie_married",
        maritalStatus = "Married"
    )

    private val junnieMarried = junnie.copy(
        id = "junnie_married",
        spouseId = clara.id,
        maritalStatus = "Married"
    )

    @Test
    fun `1_biologicalChildModeCompletelyHidesAdoptiveSectionAndLocksBioPill`() {
        val plan = AddChildBiologicalParentDialogHelper.resolveParentFormUiPlan(
            childModeExtra = CHILD_MODE_BIOLOGICAL,
            presetIsAdoptive = false,
            hasExistingAdoptiveParent = false,
            hasExistingBirthParent = true
        )
        assertEquals(ParentFormVisibilityMode.STRICT_BIOLOGICAL, plan.mode)
        assertFalse("Adoptive section MUST vanish completely in Biological Child mode", plan.showAdoptiveSection)
        assertFalse(plan.expandAdoptiveByDefault)
        assertFalse(plan.showBirthParentsToggle)
        assertTrue(plan.expandBirthParentsByDefault)
        assertTrue("Biological badge must stay locked in Biological Child mode", plan.lockBiologicalRelTypePills)
    }

    @Test
    fun `2_biologicalSingleFatherPresetAssignsBioFatherOnlyWithZeroAdoptiveSlots`() {
        val slots = AddChildBiologicalParentDialogHelper.resolvePresetParentSlots(
            primaryParent = junnie,
            otherParent = null,
            coParentChoice = CoParentChoice.UNKNOWN.name,
            childModeExtra = CHILD_MODE_BIOLOGICAL,
            presetIsAdoptive = false
        )
        assertFalse(slots.isAdoptiveMode)
        assertEquals(junnie.id, slots.bioFatherId)
        assertNull(slots.bioMotherId)
        assertNull(slots.adoptiveFatherId)
        assertNull(slots.adoptiveMotherId)
    }

    @Test
    fun `3_biologicalMarriedCoParentsAssignsBothBiologicalSlotsOnly`() {
        val slots = AddChildBiologicalParentDialogHelper.resolvePresetParentSlots(
            primaryParent = junnieMarried,
            otherParent = clara,
            coParentChoice = CoParentChoice.CURRENT_SPOUSE.name,
            childModeExtra = CHILD_MODE_BIOLOGICAL,
            presetIsAdoptive = false
        )
        assertFalse(slots.isAdoptiveMode)
        assertEquals(junnieMarried.id, slots.bioFatherId)
        assertEquals(clara.id, slots.bioMotherId)
        assertNull(slots.adoptiveFatherId)
        assertNull(slots.adoptiveMotherId)
    }

    @Test
    fun `4_adoptiveSingleParentModeAssignsAdoptiveSlotOnlyAndCollapsesBirthParents`() {
        val plan = AddChildBiologicalParentDialogHelper.resolveParentFormUiPlan(
            childModeExtra = CHILD_MODE_ADOPTIVE,
            presetIsAdoptive = true,
            hasExistingAdoptiveParent = true,
            hasExistingBirthParent = false
        )
        assertEquals(ParentFormVisibilityMode.LEGAL_ADOPTIVE, plan.mode)
        assertTrue(plan.showAdoptiveSection)
        assertTrue("Adoptive slots must be expanded at top in Legal Adoptive mode", plan.expandAdoptiveByDefault)
        assertTrue("Optional birth parents toggle must be available for RA 11642 Dual Parentage", plan.showBirthParentsToggle)
        assertFalse("Optional birth parents should start collapsed unless already filled", plan.expandBirthParentsByDefault)

        val slots = AddChildBiologicalParentDialogHelper.resolvePresetParentSlots(
            primaryParent = junnie,
            otherParent = null,
            coParentChoice = CoParentChoice.ADOPTIVE_SINGLE.name,
            childModeExtra = CHILD_MODE_ADOPTIVE,
            presetIsAdoptive = true
        )
        assertTrue(slots.isAdoptiveMode)
        assertNull("Birth father must stay null in pure adoptive flow", slots.bioFatherId)
        assertNull("Birth mother must stay null in pure adoptive flow", slots.bioMotherId)
        assertEquals(junnie.id, slots.adoptiveFatherId)
        assertNull(slots.adoptiveMotherId)
    }

    @Test
    fun `5_adoptiveJointCoupleAssignsBothAdoptiveSlotsAndKeepsZeroBloodline`() {
        val slots = AddChildBiologicalParentDialogHelper.resolvePresetParentSlots(
            primaryParent = junnieMarried,
            otherParent = clara,
            coParentChoice = CoParentChoice.ADOPTIVE_WITH_SPOUSE.name,
            childModeExtra = CHILD_MODE_ADOPTIVE,
            presetIsAdoptive = true
        )
        assertTrue(slots.isAdoptiveMode)
        assertNull(slots.bioFatherId)
        assertNull(slots.bioMotherId)
        assertEquals(junnieMarried.id, slots.adoptiveFatherId)
        assertEquals(clara.id, slots.adoptiveMotherId)

        val adoptedChild = Person(
            id = "adopted_child_1",
            firstName = "Mateo",
            lastName = "Ojeda",
            gender = "Male",
            birthDate = "2018-05-01",
            fatherId = slots.bioFatherId,
            motherId = slots.bioMotherId,
            adoptiveFatherId = slots.adoptiveFatherId,
            adoptiveMotherId = slots.adoptiveMotherId
        )
        val trace = BloodlineTracer().trace(
            junnieMarried.id,
            adoptedChild.id,
            listOf(junnieMarried, clara, adoptedChild).associateBy { it.id }
        )
        assertEquals(0.0, trace.sharedBloodPercentage, 0.001)
    }

    @Test
    fun `6_generalAndEditModesCollapseAdoptiveWhenEmptyAndAutoExpandWhenFilled`() {
        val emptyPlan = AddChildBiologicalParentDialogHelper.resolveParentFormUiPlan(
            childModeExtra = null,
            presetIsAdoptive = false,
            hasExistingAdoptiveParent = false
        )
        assertEquals(ParentFormVisibilityMode.GENERAL, emptyPlan.mode)
        assertTrue(emptyPlan.showAdoptiveSection)
        assertFalse("General/Edit must collapse Adoptive Parents when none are linked", emptyPlan.expandAdoptiveByDefault)

        val filledPlan = AddChildBiologicalParentDialogHelper.resolveParentFormUiPlan(
            childModeExtra = null,
            presetIsAdoptive = false,
            hasExistingAdoptiveParent = true
        )
        assertEquals(ParentFormVisibilityMode.GENERAL, filledPlan.mode)
        assertTrue(filledPlan.showAdoptiveSection)
        assertTrue("General/Edit must auto-expand when an adoptive parent is already linked", filledPlan.expandAdoptiveByDefault)
    }

    @Test
    fun `7_findLivingAdoptiveCoSpouseAllowsActiveLivingSpouseAndSkipsDeceasedOrAnnulled`() {
        val active = AddChildBiologicalParentDialogHelper.findLivingAdoptiveCoSpouse(
            junnieMarried,
            listOf(junnieMarried, clara)
        )
        assertNotNull(active)
        assertEquals(clara.id, active?.id)

        val lateClara = clara.copy(isLiving = false, deathDate = "2020-01-10")
        assertNull(
            "Deceased spouse must not be suggested for new joint adoption",
            AddChildBiologicalParentDialogHelper.findLivingAdoptiveCoSpouse(junnieMarried, listOf(junnieMarried, lateClara))
        )

        val annulledJunnie = junnieMarried.copy(
            maritalStatus = "Annulled",
            marriageRecords = listOf(MarriageRecord(spouseId = clara.id, status = "Annulled"))
        )
        assertNull(
            "Annulled spouse must not be suggested for new joint adoption",
            AddChildBiologicalParentDialogHelper.findLivingAdoptiveCoSpouse(annulledJunnie, listOf(annulledJunnie, clara))
        )
    }
}
