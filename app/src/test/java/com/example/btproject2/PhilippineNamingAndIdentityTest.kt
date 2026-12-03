package com.example.btproject2

import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.models.UserProfile
import com.example.btproject2.utils.DuplicateDetector
import com.example.btproject2.utils.PhilippineNameRules
import com.example.btproject2.utils.RegistrationValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 1 Verification Suite:
 * - Flexible Philippine naming suggestions (Standard PH, Father's Only, Mother's Only, Custom)
 * - Maiden / Birth surname preservation
 * - Generational suffix normalization & soft non-blocking warnings
 * - RegistrationValidator support for suffixes and middle initials
 * - Safe duplicate detection & planTreeDeduplication (never merging Sr. vs Jr. or distinct middle names)
 */
class PhilippineNamingAndIdentityTest {

    @Test
    fun `surname styles produce accurate suggestions for married, solo mother, and modern choices`() {
        val father = Person(
            id = "f1",
            firstName = "Roberto",
            middleName = "Mendoza",
            lastName = "Dela Cruz",
            suffix = "Sr.",
            gender = "Male"
        )
        val mother = Person(
            id = "m1",
            firstName = "Elena",
            middleName = "Santos",
            lastName = "Dela Cruz", // took husband's surname on marriage
            maidenName = "Reyes", // preserved birth surname
            gender = "Female"
        )

        // 1. Standard PH with married parents -> Mother's MAIDEN surname as middle, Father's as last
        val (stdMid, stdLast) = PhilippineNameRules.suggestChildNames(father, mother, PhilippineNameRules.SurnameStyle.STANDARD_PH)
        assertEquals("Reyes", stdMid)
        assertEquals("Dela Cruz", stdLast)

        // 2. Standard PH with solo mother -> Mother's birth surname as Last Name, blank Middle Name (Art. 176)
        val (soloMid, soloLast) = PhilippineNameRules.suggestChildNames(null, mother, PhilippineNameRules.SurnameStyle.STANDARD_PH)
        assertEquals("", soloMid)
        assertEquals("Reyes", soloLast)

        // 3. Modern optional preference: Father's Only (no middle name)
        val (fOnlyMid, fOnlyLast) = PhilippineNameRules.suggestChildNames(father, mother, PhilippineNameRules.SurnameStyle.FATHER_ONLY)
        assertEquals("", fOnlyMid)
        assertEquals("Dela Cruz", fOnlyLast)

        // 4. Modern optional preference: Mother's Only even when father is known (Alanis III v. CA, 2020)
        val (mOnlyMid, mOnlyLast) = PhilippineNameRules.suggestChildNames(father, mother, PhilippineNameRules.SurnameStyle.MOTHER_ONLY)
        assertEquals("", mOnlyMid)
        assertEquals("Reyes", mOnlyLast)
    }

    @Test
    fun `suffix normalization and soft suffix warnings work accurately without blocking`() {
        assertEquals("Jr.", PhilippineNameRules.normalizeSuffix("jr"))
        assertEquals("Jr.", PhilippineNameRules.normalizeSuffix("JR."))
        assertEquals("Sr.", PhilippineNameRules.normalizeSuffix("sr"))
        assertEquals("III", PhilippineNameRules.normalizeSuffix("iii"))
        assertEquals("", PhilippineNameRules.normalizeSuffix("None"))

        // Soft warning for female Jr.
        val femaleWarn = PhilippineNameRules.softSuffixWarning("Maria", "Female", "Jr.", null)
        assertNotNull(femaleWarn)

        // Matched father first name + Jr. -> no warning
        val father = Person(id = "f1", firstName = "Juan", lastName = "Dela Cruz", gender = "Male")
        assertNull(PhilippineNameRules.softSuffixWarning("Juan", "Male", "Jr.", father))

        // Different first name with Jr. -> gentle warning only
        assertNotNull(PhilippineNameRules.softSuffixWarning("Pedro", "Male", "Jr.", father))
    }

    @Test
    fun `name field validation blocks digits and symbols while permitting accented Filipino names`() {
        assertNotNull(PhilippineNameRules.validateNameField("Juan123", "First Name", required = true))
        assertNotNull(PhilippineNameRules.validateNameField("Maria@#", "Last Name", required = true))
        assertNull(PhilippineNameRules.validateNameField("Ma. Niño De La Cruz-Santos", "Last Name", required = true))
        assertNull(PhilippineNameRules.validateNameField("", "Middle Name", required = false))
        assertEquals("Reyes y Santos", PhilippineNameRules.toTitleCaseName("  reyes   Y  santos "))
        assertEquals("Juan de la Cruz", PhilippineNameRules.toTitleCaseName("juan de la cruz"))
        assertEquals("de la Cruz", PhilippineNameRules.toTitleCaseName("de la cruz"))
        assertEquals("del Rosario", PhilippineNameRules.toTitleCaseName("del rosario"))
        assertEquals("de los Santos", PhilippineNameRules.toTitleCaseName("DE LOS SANTOS"))
        assertEquals("Del", PhilippineNameRules.toTitleCaseName("del"))
    }

    @Test
    fun `Person and UserProfile middleInitial always uppercases`() {
        val p = Person(id = "1", firstName = "Maria", middleName = "del Rosario", lastName = "Santos")
        assertEquals("D.", p.middleInitial)

        val u = UserProfile(id = "u1", firstName = "Maria", middleName = "del Rosario", lastName = "Santos", suffix = "II")
        assertEquals("D.", u.middleInitial)
        assertEquals("Maria D. Santos II", u.standardDisplayName)
    }

    @Test
    fun `RegistrationValidator accepts suffixes and middle initials while keeping strict R Tan rejection`() {
        assertTrue(RegistrationValidator.validateFullName("Juan R. Dela Cruz Jr.") is RegistrationValidator.FieldResult.Valid)
        assertTrue(RegistrationValidator.validateFullName("Carlos Mendoza Sr.") is RegistrationValidator.FieldResult.Valid)
        assertTrue(RegistrationValidator.validateFullName("Pedro Santos V") is RegistrationValidator.FieldResult.Valid)
        assertTrue(RegistrationValidator.validateFullName("R Tan") is RegistrationValidator.FieldResult.Invalid)
    }

    @Test
    fun `planTreeDeduplication and DuplicateDetector never merge Sr and Jr or distinct middle names`() {
        val sr = Person(
            id = "p_sr",
            firstName = "Juan",
            middleName = "Reyes",
            lastName = "Dela Cruz",
            suffix = "Sr.",
            gender = "Male",
            birthDate = "1970-05-01"
        )
        val jrSameYearEdge = Person(
            id = "p_jr",
            firstName = "Juan",
            middleName = "Reyes",
            lastName = "Dela Cruz",
            suffix = "Jr.",
            gender = "Male",
            birthDate = "1970-05-01"
        )
        val cousinDistinctMid = Person(
            id = "p_cousin",
            firstName = "Juan",
            middleName = "Santos",
            lastName = "Dela Cruz",
            suffix = "Sr.",
            gender = "Male",
            birthDate = "1970-05-01"
        )

        val dedupPlan = FirestoreHelper.planTreeDeduplication(listOf(sr, jrSameYearEdge, cousinDistinctMid))
        assertEquals("Distinct suffix/middleName members must NOT be merged", 3, dedupPlan.cleanedMembers.size)
        assertTrue(dedupPlan.duplicateIdsToDelete.isEmpty())

        val detector = DuplicateDetector()
        val foundDups = detector.findPossibleDuplicates(jrSameYearEdge, listOf(sr, cousinDistinctMid))
        assertFalse("Sr. and Jr. must not be flagged as duplicates", foundDups.any { it.id == sr.id })
        assertFalse("Distinct middle name cousin must not be flagged", foundDups.any { it.id == cousinDistinctMid.id })
    }
}
