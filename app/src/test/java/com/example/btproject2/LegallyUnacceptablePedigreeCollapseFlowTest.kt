package com.example.btproject2

import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.engine.ConflictScanner
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.MemberLinkingEligibilityEngine
import com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole
import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the unified "Legally Unacceptable Biological Unions & Pedigree Collapse" flow across:
 * - Biological parent pickers (Add Member / Edit Member / Member Detail)
 * - Existing child linking (ChildLinkingEligibilityEngine)
 * - Live on-the-spot form validation (MemberFormLiveValidator)
 * - Central FamilyRelationshipService (biological child allowed when confirmed; Art. 37/38 marriage still blocked)
 * - Tree Health Audit / ConflictScanner (CONFIRM_PEDIGREE_COLLAPSE option)
 * - Universal physical impossibility guards (self, age < 12, same person as both parents, loops)
 */
class LegallyUnacceptablePedigreeCollapseFlowTest {

    private fun buildExtendedFamily(): List<Person> {
        val grandpa = Person(
            id = "gf", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Sr.",
            gender = "Male", birthDate = "1955-01-10", spouseId = "gm", treeId = "t1"
        )
        val grandma = Person(
            id = "gm", firstName = "Rosario", lastName = "Ojeda", maidenName = "Cruz",
            gender = "Female", birthDate = "1958-04-12", spouseId = "gf", treeId = "t1"
        )
        // Children of Grandpa + Grandma (Siblings)
        val son = Person(
            id = "son", firstName = "Junnie", lastName = "Ojeda",
            gender = "Male", birthDate = "1978-06-15", fatherId = "gf", motherId = "gm",
            spouseId = "sonWife", treeId = "t1"
        )
        val sonWife = Person(
            id = "sonWife", firstName = "Elena", lastName = "Ojeda", maidenName = "Diaz",
            gender = "Female", birthDate = "1980-03-20", spouseId = "son", treeId = "t1"
        )
        val daughter = Person(
            id = "dau", firstName = "Rica", lastName = "Ojeda",
            gender = "Female", birthDate = "1981-09-05", fatherId = "gf", motherId = "gm",
            spouseId = "dauHusband", treeId = "t1"
        )
        val dauHusband = Person(
            id = "dauHusband", firstName = "Marco", lastName = "Santos",
            gender = "Male", birthDate = "1979-11-11", spouseId = "dau", treeId = "t1"
        )
        // Grandchildren (First Cousins to each other; Niece/Nephew to Uncle/Aunt)
        val granddaughter = Person(
            id = "gd", firstName = "Pichi", lastName = "Ojeda",
            gender = "Female", birthDate = "2002-05-14", fatherId = "son", motherId = "sonWife",
            treeId = "t1"
        )
        val grandsonCousin = Person(
            id = "gs", firstName = "Carlo", lastName = "Santos",
            gender = "Male", birthDate = "2001-08-22", fatherId = "dauHusband", motherId = "dau",
            treeId = "t1"
        )
        return listOf(grandpa, grandma, son, sonWife, daughter, dauHusband, granddaughter, grandsonCousin)
    }

    @Test
    fun `parent picker keeps grandfather-granddaughter and close-kin co-parents eligible with Pedigree Collapse tag`() {
        val members = buildExtendedFamily()
        val grandpa = members.first { it.id == "gf" }
        val son = members.first { it.id == "son" }
        val daughter = members.first { it.id == "dau" }
        val granddaughter = members.first { it.id == "gd" }
        val grandsonCousin = members.first { it.id == "gs" }

        val draftBaby = Person(
            id = "new_baby", firstName = "Select", lastName = "Ojeda",
            gender = "Male", birthDate = "2024-02-01", treeId = "t1"
        )

        // 1. Grandfather selected as Father -> Mother picker keeps Granddaughter & Daughter eligible with PEDIGREE COLLAPSE warning
        val motherPartitionForGrandpa = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = draftBaby.copy(fatherId = grandpa.id),
            allMembers = members,
            otherParent = grandpa,
            allowConsanguineousCoParentsForReview = true
        )
        val gdCandidate = motherPartitionForGrandpa.eligible.find { it.person.id == granddaughter.id }
        assertNotNull("Granddaughter must stay eligible for explicit biological confirmation", gdCandidate)
        assertTrue(gdCandidate!!.isLegallyUnacceptableReview)
        assertEquals("PEDIGREE COLLAPSE", gdCandidate.legalWarningBadge)
        assertTrue(gdCandidate.subtitle.contains("Legally Unacceptable", ignoreCase = true))

        val dauCandidate = motherPartitionForGrandpa.eligible.find { it.person.id == daughter.id }
        assertNotNull("Father + Daughter must stay eligible for explicit biological confirmation", dauCandidate)
        assertTrue(dauCandidate!!.isLegallyUnacceptableReview)
        assertEquals("PEDIGREE COLLAPSE", dauCandidate.legalWarningBadge)

        // 2. Brother (son) selected as Father -> Sister (daughter) stays eligible with PEDIGREE COLLAPSE
        val motherPartitionForBrother = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = draftBaby.copy(fatherId = son.id),
            allMembers = members,
            otherParent = son,
            allowConsanguineousCoParentsForReview = true
        )
        val sisterCand = motherPartitionForBrother.eligible.find { it.person.id == daughter.id }
        assertNotNull("Brother + Sister must stay eligible for biological birth recording", sisterCand)
        assertTrue(sisterCand!!.isLegallyUnacceptableReview)
        assertEquals("PEDIGREE COLLAPSE", sisterCand.legalWarningBadge)

        // 3. First Cousin (grandsonCousin) selected as Father -> First Cousin (granddaughter) & Aunt (daughter) stay eligible
        val motherPartitionForCousin = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = draftBaby.copy(fatherId = grandsonCousin.id),
            allMembers = members,
            otherParent = grandsonCousin,
            allowConsanguineousCoParentsForReview = true
        )
        val cousinCand = motherPartitionForCousin.eligible.find { it.person.id == granddaughter.id }
        assertNotNull("First Cousins must stay eligible for biological birth recording", cousinCand)
        assertTrue(cousinCand!!.isLegallyUnacceptableReview)
        assertEquals("PEDIGREE COLLAPSE", cousinCand.legalWarningBadge)

        // 4. Uncle (dauHusband is unrelated, son is uncle of grandsonCousin; test Aunt + Nephew -> daughter + grandsonCousin's mother/son)
        // Test Uncle (son) + Niece (granddaughter is son's daughter, let's check Father + Daughter already covered; test Uncle son -> niece via daughter)
        val niece = Person(
            id = "niece", firstName = "Mia", lastName = "Santos",
            gender = "Female", birthDate = "2003-07-07", fatherId = "dauHusband", motherId = "dau", treeId = "t1"
        )
        val uncleMotherPartition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = draftBaby.copy(fatherId = son.id),
            allMembers = members + niece,
            otherParent = son,
            allowConsanguineousCoParentsForReview = true
        )
        val nieceCand = uncleMotherPartition.eligible.find { it.person.id == niece.id }
        assertNotNull("Uncle + Niece must stay eligible for biological birth recording", nieceCand)
        assertTrue(nieceCand!!.isLegallyUnacceptableReview)
        assertEquals("PEDIGREE COLLAPSE", nieceCand.legalWarningBadge)
    }

    @Test
    fun `link existing child unlocks open-slot child of granddaughter for grandfather with Pedigree Collapse confirmation`() {
        val members = buildExtendedFamily()
        val grandpa = members.first { it.id == "gf" }
        val babyWithMotherOnly = Person(
            id = "baby1", firstName = "Select", lastName = "Ojeda",
            gender = "Male", birthDate = "2024-02-01",
            motherId = "gd", fatherId = null, treeId = "t1"
        )
        val all = members + babyWithMotherOnly

        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(grandpa, all)
        val babyCand = partition.eligible.find { it.person.id == babyWithMotherOnly.id }
        assertNotNull("Open-slot baby of granddaughter must be selectable for grandfather", babyCand)
        assertTrue(babyCand!!.requiresConsanguineousConfirmation)
        assertEquals("PEDIGREE COLLAPSE", babyCand.consanguineousBadgeLabel)
        assertTrue(babyCand.canBeBiological)

        // Meanwhile granddaughter herself already has 2 parents (son + sonWife) -> must stay strictly locked
        assertTrue(partition.eligible.none { it.person.id == "gd" })
        assertTrue(partition.locked.any { it.person.id == "gd" })

        // Self & spouse & son-in-law stay strictly locked
        assertTrue(partition.eligible.none { it.person.id == "gf" })
        assertTrue(partition.eligible.none { it.person.id == "gm" })
        assertTrue(partition.eligible.none { it.person.id == "dauHusband" })
    }

    @Test
    fun `live form validator emits non-blocking Legally Unacceptable Pedigree Collapse warning instead of blocking Save`() {
        val members = buildExtendedFamily()
        val grandpa = members.first { it.id == "gf" }
        val granddaughter = members.first { it.id == "gd" }

        val draft = MemberFormLiveValidator.MemberFormDraft(
            existingPersonId = "new_baby",
            treeId = "t1",
            firstName = "Select",
            lastName = "Ojeda",
            gender = "Male",
            birthDate = "2024-02-01",
            father = grandpa,
            mother = granddaughter
        )

        val summary = MemberFormLiveValidator.validateMemberFormLive(draft, members)
        assertFalse("Close-family biological co-parents must NOT hard-block Save button", summary.hasBlockingErrors)

        val warning = summary.issueFor(MemberFormLiveValidator.FIELD_MOTHER)
            ?: summary.issueFor(MemberFormLiveValidator.FIELD_FATHER)
        assertNotNull("Step 2 must show the Legally Unacceptable warning banner", warning)
        assertEquals(MemberFormLiveValidator.GuardSeverity.SOFT_HINT, warning!!.severity)
        assertTrue(warning.title.contains("Legally Unacceptable", ignoreCase = true))
        assertTrue(warning.title.contains("Pedigree Collapse", ignoreCase = true))
    }

    @Test
    fun `central service allows confirmed biological child while keeping Art 37 and 38 legal marriage 100 percent blocked`() {
        val members = buildExtendedFamily()
        val service = FamilyRelationshipService()
        val grandpa = members.first { it.id == "gf" }
        val granddaughter = members.first { it.id == "gd" }
        val daughter = members.first { it.id == "dau" }
        val son = members.first { it.id == "son" }
        val grandsonCousin = members.first { it.id == "gs" }

        val treeMap = members.associateBy { it.id }.toMutableMap()

        // 1. Legal Marriage (SPOUSE) remains 100% strictly blocked for every Art. 37 & 38 pair
        assertFalse(service.checkProposedRelationship(FamilyRelationshipService.ProposedRelationshipType.SPOUSE, grandpa.id, granddaughter.id, treeMap).isAllowed)
        assertFalse(service.checkProposedRelationship(FamilyRelationshipService.ProposedRelationshipType.SPOUSE, grandpa.id, daughter.id, treeMap).isAllowed)
        assertFalse(service.checkProposedRelationship(FamilyRelationshipService.ProposedRelationshipType.SPOUSE, son.id, daughter.id, treeMap).isAllowed)
        assertFalse(service.checkProposedRelationship(FamilyRelationshipService.ProposedRelationshipType.SPOUSE, grandsonCousin.id, granddaughter.id, treeMap).isAllowed)

        // 2. Confirmed biological child passes central service & audits as WARNING (not CRITICAL_ERROR)
        val confirmedBaby = Person(
            id = "select_id", firstName = "Select", lastName = "Ojeda",
            gender = "Male", birthDate = "2024-02-01",
            fatherId = grandpa.id, motherId = granddaughter.id,
            isVerifiedConsanguineousBirth = true,
            consanguineousParentageNote = "Legally unacceptable union (Grandfather & Granddaughter)",
            treeId = "t1"
        )
        treeMap[confirmedBaby.id] = confirmedBaby

        val bioCheck = service.checkProposedRelationship(
            type = FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_CHILD,
            primaryPersonId = grandpa.id,
            secondaryPersonId = confirmedBaby.id,
            tree = treeMap
        )
        assertTrue("Confirmed biological child link must be allowed by FamilyRelationshipService", bioCheck.isAllowed)

        val audit = service.auditFamilyTree(treeMap)
        assertTrue("Tree with confirmed pedigree collapse birth has 0 critical errors", audit.isValid)
        assertTrue(
            "Audit surfaces Legally Unacceptable · Pedigree Collapse warning",
            audit.warnings.any { it.title.contains("Pedigree Collapse", ignoreCase = true) }
        )
    }

    @Test
    fun `conflict scanner offers Confirm Real Child Pedigree Collapse option for unconfirmed prohibited co-parent birth`() {
        val members = buildExtendedFamily()
        val unconfirmedBaby = Person(
            id = "legacy_baby", firstName = "Select", lastName = "Ojeda",
            gender = "Male", birthDate = "2024-02-01",
            fatherId = "gf", motherId = "gd",
            isVerifiedConsanguineousBirth = false,
            treeId = "t1"
        )
        val conflicts = ConflictScanner().scanAll(members + unconfirmedBaby)
        val coParentConflict = conflicts.firstOrNull { it.type == "prohibited_coparents" && it.personId == "legacy_baby" }
        assertNotNull("Unconfirmed prohibited co-parent birth must be flagged in Tree Health Audit", coParentConflict)
        val confirmOption = coParentConflict!!.options.firstOrNull {
            it.actionType == ConflictScanner.ResolutionActionType.CONFIRM_PEDIGREE_COLLAPSE
        }
        assertNotNull("ConflictScanner must offer CONFIRM_PEDIGREE_COLLAPSE option", confirmOption)
        assertEquals("Pedigree Collapse", confirmOption!!.tag)
        assertEquals("warning", confirmOption.tagType)
    }

    @Test
    fun `universal physical impossibilities remain strictly blocked`() {
        val members = buildExtendedFamily()
        val grandpa = members.first { it.id == "gf" }
        val tooYoungChild = Person(
            id = "kid_young", firstName = "Young", lastName = "Ojeda",
            gender = "Female", birthDate = "2020-01-01", treeId = "t1"
        )
        val baby2024 = Person(
            id = "baby_2024", firstName = "Baby", lastName = "Ojeda",
            gender = "Male", birthDate = "2024-01-01", treeId = "t1"
        )

        // Same person as both Father & Mother -> strictly blocked (NOT override-eligible)
        val samePersonCheck = FamilyLinkValidator.validateCoParents(grandpa, grandpa, members)
        assertFalse(samePersonCheck.isValid)
        assertFalse(FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(samePersonCheck))

        // Parent under biological age 12 (4 years old at childbirth) -> strictly restricted in picker
        val motherPartition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = baby2024,
            allMembers = members + tooYoungChild,
            allowConsanguineousCoParentsForReview = true
        )
        assertTrue(motherPartition.eligible.none { it.person.id == tooYoungChild.id })
        assertTrue(motherPartition.restricted.any { it.person.id == tooYoungChild.id })

        // Self-parenting -> strictly restricted
        val selfPartition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.FATHER,
            draftPerson = grandpa,
            allMembers = members,
            allowConsanguineousCoParentsForReview = true
        )
        assertTrue(selfPartition.eligible.none { it.person.id == grandpa.id })
    }
}
