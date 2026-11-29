package com.example.btproject2

import com.example.btproject2.models.Person
import com.example.btproject2.models.UserProfile
import com.example.btproject2.utils.OnboardingIdentityHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingIdentityHelperTest {

    @Test
    fun `raw email or placeholder never leaks into greeting or initial profile`() {
        assertTrue(OnboardingIdentityHelper.isLikelyEmailOrPlaceholder("newuser@kintrace.ph"))
        assertTrue(OnboardingIdentityHelper.isLikelyEmailOrPlaceholder("newuser"))
        assertTrue(OnboardingIdentityHelper.isLikelyEmailOrPlaceholder(""))
        assertFalse(OnboardingIdentityHelper.isLikelyEmailOrPlaceholder("Maria"))

        val greeting = OnboardingIdentityHelper.resolveFriendlyGreetingName(
            profile = UserProfile(displayName = "newuser@kintrace.ph", email = "newuser@kintrace.ph"),
            authDisplayName = "newuser@kintrace.ph",
            authEmail = "newuser@kintrace.ph"
        )
        assertEquals("Friend", greeting)

        val fields = OnboardingIdentityHelper.resolveInitialProfileFields(
            profile = UserProfile(displayName = "newuser@kintrace.ph"),
            authDisplayName = "newuser@kintrace.ph"
        )
        assertFalse(fields.wasPrefilled)
        assertEquals("", fields.firstName)
        assertEquals("", fields.lastName)
    }

    @Test
    fun `registered structured user profile pre-fills all four Philippine name parts`() {
        val profile = UserProfile(
            firstName = "Maria",
            middleName = "Reyes",
            lastName = "Santos",
            suffix = "Jr"
        )
        assertEquals("Maria", OnboardingIdentityHelper.resolveFriendlyGreetingName(profile, null, null))

        val fields = OnboardingIdentityHelper.resolveInitialProfileFields(profile, "ignored")
        assertTrue(fields.wasPrefilled)
        assertEquals("Maria", fields.firstName)
        assertEquals("Reyes", fields.middleName)
        assertEquals("Santos", fields.lastName)
        assertEquals("Jr.", fields.suffix)

        val suggestions = OnboardingIdentityHelper.suggestTreeNames(fields.lastName, fields.middleName)
        assertEquals(
            listOf("Santos Family", "Santos Clan", "Santos–Reyes Family"),
            suggestions
        )
    }

    @Test
    fun `auth display name without profile splits middle name and suffix cleanly`() {
        val fields = OnboardingIdentityHelper.resolveInitialProfileFields(
            profile = null,
            authDisplayName = "Juan dela Cruz III"
        )
        assertTrue(fields.wasPrefilled)
        assertEquals("Juan", fields.firstName)
        assertEquals("dela", fields.middleName)
        assertEquals("Cruz", fields.lastName)
        assertEquals("III", fields.suffix)
    }

    @Test
    fun `grow from you tracks spouse child and parent in any order up to 3 of 3`() {
        val self = Person(id = "self_1", firstName = "Maria", lastName = "Santos", gender = "Female")
        val initial = OnboardingIdentityHelper.computeGrowFromYouState(self, listOf(self))
        assertEquals(0, initial.completedCount)
        assertFalse(initial.isAllComplete)

        // 1. Add Spouse first
        val spouse = Person(id = "sp_1", firstName = "Carlos", lastName = "Mendoza", spouseId = "self_1")
        val selfMarried = self.copy(spouseId = "sp_1")
        val step1 = OnboardingIdentityHelper.computeGrowFromYouState(selfMarried, listOf(selfMarried, spouse))
        assertEquals(1, step1.completedCount)
        assertTrue(step1.hasSpouse)
        assertFalse(step1.hasChild)
        assertFalse(step1.hasParent)
        assertFalse(step1.isAllComplete)

        // 2. Add Child second
        val child = Person(id = "ch_1", firstName = "Lucas", lastName = "Santos", motherId = "self_1", fatherId = "sp_1")
        val step2 = OnboardingIdentityHelper.computeGrowFromYouState(selfMarried, listOf(selfMarried, spouse, child))
        assertEquals(2, step2.completedCount)
        assertTrue(step2.hasSpouse)
        assertTrue(step2.hasChild)
        assertFalse(step2.hasParent)
        assertFalse(step2.isAllComplete)

        // 3. Add Parent last -> 3 of 3 complete!
        val mother = Person(id = "mom_1", firstName = "Elena", lastName = "Reyes", gender = "Female")
        val selfComplete = selfMarried.copy(motherId = "mom_1")
        val step3 = OnboardingIdentityHelper.computeGrowFromYouState(selfComplete, listOf(selfComplete, spouse, child, mother))
        assertEquals(3, step3.completedCount)
        assertTrue(step3.hasParent)
        assertTrue(step3.hasSpouse)
        assertTrue(step3.hasChild)
        assertTrue(step3.isAllComplete)
    }
}
