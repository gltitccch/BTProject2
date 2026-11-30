package com.example.btproject2

import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.models.Person
import com.example.btproject2.utils.KinshipNodeLabelHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KinshipNodeLabelTest {

    @Test
    fun formatShortNodeLabel_focalAndPrivacyAndDeceasedStripping() {
        assertEquals("You", KinshipNodeLabelHelper.formatShortNodeLabel("SELF", isFocal = true, hideIdentity = false))
        assertEquals("You", KinshipNodeLabelHelper.formatShortNodeLabel("PATRIARCH", isFocal = true, hideIdentity = true))
        assertEquals("Relative", KinshipNodeLabelHelper.formatShortNodeLabel("MOTHER", isFocal = false, hideIdentity = true))
        assertEquals("Grandmother", KinshipNodeLabelHelper.formatShortNodeLabel("Late · GRANDMOTHER", isFocal = false, hideIdentity = false))
        assertEquals("Great-Grandmother", KinshipNodeLabelHelper.formatShortNodeLabel("GREAT-GRANDMOTHER", isFocal = false, hideIdentity = false))
        assertEquals("1st Cousin", KinshipNodeLabelHelper.formatShortNodeLabel("1ST COUSIN", isFocal = false, hideIdentity = false))
        assertEquals("Brother-in-Law", KinshipNodeLabelHelper.formatShortNodeLabel("BROTHER-IN-LAW", isFocal = false, hideIdentity = false))
        assertEquals("Adoptive Father", KinshipNodeLabelHelper.formatShortNodeLabel("ADOPTIVE FATHER", isFocal = false, hideIdentity = false))
        assertEquals("Relative", KinshipNodeLabelHelper.formatShortNodeLabel("Family Member", isFocal = false, hideIdentity = false))
    }

    @Test
    fun computeZoomFadeAlpha_fadesNonFocalAndPreservesFocalAndExports() {
        assertEquals(255, KinshipNodeLabelHelper.computeZoomFadeAlpha(1.0f, isFocal = false, isExportPass = false))
        assertEquals(255, KinshipNodeLabelHelper.computeZoomFadeAlpha(0.62f, isFocal = false, isExportPass = false))
        val midAlpha = KinshipNodeLabelHelper.computeZoomFadeAlpha(0.55f, isFocal = false, isExportPass = false)
        assertTrue("Expected partial fade alpha at 0.55x, got $midAlpha", midAlpha in 100..155)
        assertEquals(0, KinshipNodeLabelHelper.computeZoomFadeAlpha(0.48f, isFocal = false, isExportPass = false))
        assertEquals(0, KinshipNodeLabelHelper.computeZoomFadeAlpha(0.30f, isFocal = false, isExportPass = false))
        assertEquals(255, KinshipNodeLabelHelper.computeZoomFadeAlpha(0.30f, isFocal = true, isExportPass = false))
        assertEquals(255, KinshipNodeLabelHelper.computeZoomFadeAlpha(0.30f, isFocal = false, isExportPass = true))
    }

    @Test
    fun kinshipTitlesUpdateAutomaticallyWhenFocusChanges() {
        val grandma = Person(id = "g1", firstName = "Juana", lastName = "Quinto", gender = "Female", isLiving = false)
        val mother = Person(id = "m1", firstName = "Elena", lastName = "Quinto", gender = "Female", motherId = "g1", isLiving = true)
        val father = Person(id = "f1", firstName = "Mateo", lastName = "Santos", gender = "Male", spouseId = "m1", isLiving = true)
        val child = Person(id = "c1", firstName = "Maria", lastName = "Santos", gender = "Female", fatherId = "f1", motherId = "m1", isLiving = true)
        val family = listOf(grandma, mother, father, child)

        // Focus on Maria (child)
        val fromChild = KinshipTitleHelper.resolveAllTitles(family, child)
        assertEquals("Mother", KinshipNodeLabelHelper.formatShortNodeLabel(fromChild["m1"] ?: "", false, false))
        assertEquals("Father", KinshipNodeLabelHelper.formatShortNodeLabel(fromChild["f1"] ?: "", false, false))
        assertEquals("Grandmother", KinshipNodeLabelHelper.formatShortNodeLabel(fromChild["g1"] ?: "", false, false))

        // Focus switches to Elena (mother)
        val fromMother = KinshipTitleHelper.resolveAllTitles(family, mother)
        assertEquals("Mother", KinshipNodeLabelHelper.formatShortNodeLabel(fromMother["g1"] ?: "", false, false))
        assertEquals("Daughter", KinshipNodeLabelHelper.formatShortNodeLabel(fromMother["c1"] ?: "", false, false))
    }
}
