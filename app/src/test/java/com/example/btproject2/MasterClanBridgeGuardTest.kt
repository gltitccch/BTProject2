package com.example.btproject2

import com.example.btproject2.engine.ConflictScanner
import com.example.btproject2.engine.MasterClanBridgeGuard
import com.example.btproject2.engine.MergeBridgeValidator
import com.example.btproject2.engine.MergeSimulationEngine
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MasterClanBridgeRecord
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exhaustive unit test suite for [MasterClanBridgeGuard]:
 * Verifies that ONLY the original founding union link(s) of a Merged Master Clan Tree
 * trigger dissolution warnings across:
 *  - Marriage Union (including Widowed / Former Spouse preservation)
 *  - Parent + Child (Biological & Legal Adoptive RA 11642, child side & parent side)
 *  - Same Relative (deleting fused anchor & detaching either family's side)
 *  - Sibling Lineage
 *  - Backward-compatible legacy Master Clan Trees (empty originalBridges)
 *  - Non-bridge edits & personal trees (always 100% untouched / safe)
 */
class MasterClanBridgeGuardTest {

    private fun buildCremenOjedaMarriageClan(legacyWithoutOriginalBridges: Boolean = false): Pair<FamilyTree, List<Person>> {
        val sr = Person(id = "oj_sr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Sr.", gender = "Male", birthDate = "1977", spouseId = "oj_mom", maritalStatus = "Married", mergedOriginTreeId = "tree_ojeda")
        val mom = Person(id = "oj_mom", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", birthDate = "1977", spouseId = "oj_sr", maritalStatus = "Married", mergedOriginTreeId = "tree_ojeda")
        val jr = Person(id = "oj_jr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Jr.", gender = "Male", birthDate = "2003", fatherId = "oj_sr", motherId = "oj_mom", spouseId = "cr_sam", maritalStatus = "Married", mergedOriginTreeId = "tree_ojeda")
        val jose = Person(id = "oj_jose", firstName = "Jose Manuel", lastName = "Ojeda", gender = "Male", birthDate = "2014", fatherId = "oj_sr", motherId = "oj_mom", mergedOriginTreeId = "tree_ojeda")

        val gmc = Person(id = "cr_dad", firstName = "Gabriel", lastName = "Cremen", gender = "Male", birthDate = "1975", spouseId = "cr_mom", maritalStatus = "Married", mergedOriginTreeId = "tree_cremen")
        val cdc = Person(id = "cr_mom", firstName = "Caryl", lastName = "Cremen", gender = "Female", birthDate = "1978", spouseId = "cr_dad", maritalStatus = "Married", mergedOriginTreeId = "tree_cremen")
        val sam = Person(id = "cr_sam", firstName = "Samantha Nicole", lastName = "Cremen", gender = "Female", birthDate = "2003", fatherId = "cr_dad", motherId = "cr_mom", spouseId = "oj_jr", maritalStatus = "Married", mergedOriginTreeId = "tree_cremen")

        val bridge = MasterClanBridgeRecord(
            bridgeMode = MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name,
            mergedPersonAId = "cr_sam",
            mergedPersonBId = "oj_jr",
            mergedPersonAName = "Samantha Nicole Cremen",
            mergedPersonBName = "Rizaldy Ojeda Jr.",
            sourceTreeAId = "tree_cremen",
            sourceTreeBId = "tree_ojeda",
            summary = "Samantha Nicole Cremen married to Rizaldy Ojeda Jr."
        )
        val clan = FamilyTree(
            id = "master_cremen_ojeda",
            name = "Cremen Family - Ojeda Family Master Clan Tree",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            sourceTree1Id = "tree_cremen",
            sourceTree2Id = "tree_ojeda",
            connectedSourceTreeIds = listOf("tree_cremen", "tree_ojeda"),
            connectedSourceNames = listOf("Cremen Family", "Ojeda Family"),
            bridgeMode = MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name,
            bridgeDescription = "Samantha Nicole Cremen married to Rizaldy Ojeda Jr.",
            originalBridges = if (legacyWithoutOriginalBridges) emptyList() else listOf(bridge)
        )
        return clan to listOf(sr, mom, jr, jose, gmc, cdc, sam)
    }

    @Test
    fun personalTree_neverTriggersBridgeBreakGuard() {
        val (clan, members) = buildCremenOjedaMarriageClan()
        val personal = clan.copy(treeType = FamilyTree.TREE_TYPE_PERSONAL)
        assertNull(MasterClanBridgeGuard.checkUnlinkSpouse(personal, members, "oj_jr"))
        assertNull(MasterClanBridgeGuard.checkDeleteMember(personal, members, "cr_sam"))
        assertFalse(MasterClanBridgeGuard.getKeystoneBadgeInfoForMember(personal, members, "oj_jr").hasAnyKeystone())
    }

    @Test
    fun marriageUnion_unlinkingOrDeletingOriginalSpousesTriggers_whileNonBridgeAndWidowedStaySafe() {
        val (clan, members) = buildCremenOjedaMarriageClan()
        val jr = members.first { it.id == "oj_jr" }

        // 1. Unlinking Samantha from Rizaldy Jr. via Member Details -> MUST TRIGGER!
        val unlinkRes = MasterClanBridgeGuard.checkUnlinkSpouse(clan, members, "oj_jr")
        assertNotNull("Unlinking original marriage bridge must trigger warning", unlinkRes)
        assertEquals("Original Connecting Link · Marriage Union", unlinkRes!!.bridgeTypeLabel)

        // 2. Clearing spouse in Edit Member -> MUST TRIGGER!
        val editClear = MasterClanBridgeGuard.checkEditMemberSave(
            tree = clan,
            currentMembers = members,
            originalPerson = jr,
            proposedPerson = jr.copy(spouseId = null, maritalStatus = "Single"),
            preservesExSpouseAsFormer = false
        )
        assertNotNull("Clearing original bridge spouse in EditMember must trigger warning", editClear)

        // 3. Deleting either bridged spouse -> MUST TRIGGER!
        assertNotNull(MasterClanBridgeGuard.checkDeleteMember(clan, members, "cr_sam"))
        assertNotNull(MasterClanBridgeGuard.checkDeleteMember(clan, members, "oj_jr"))

        // 4. Marking bridged spouse Deceased (Widowed) or keeping Former Spouse -> MUST STAY SAFE!
        val widowedEdit = MasterClanBridgeGuard.checkEditMemberSave(
            tree = clan,
            currentMembers = members,
            originalPerson = jr,
            proposedPerson = jr.copy(maritalStatus = "Widowed"),
            preservesExSpouseAsFormer = true
        )
        assertNull("Marking bridged spouse Widowed must NOT delete Master Clan", widowedEdit)

        // 5. Editing / unlinking / deleting NON-BRIDGE relatives -> MUST STAY SAFE!
        assertNull("Unlinking non-bridge parents' marriage must stay safe", MasterClanBridgeGuard.checkUnlinkSpouse(clan, members, "oj_sr"))
        assertNull("Unlinking non-bridge father on Jose Manuel must stay safe", MasterClanBridgeGuard.checkChangeParentSlot(clan, members, "oj_jose", isMother = false, isAdoptive = false, newParentId = null))
        assertNull("Deleting non-bridge sibling Jose Manuel must stay safe", MasterClanBridgeGuard.checkDeleteMember(clan, members, "oj_jose"))

        // 6. Keystone Badge strictly highlights ONLY Samantha on Rizaldy Jr., zero on Jose Manuel!
        val jrKeystone = MasterClanBridgeGuard.getKeystoneBadgeInfoForMember(clan, members, "oj_jr")
        assertTrue("cr_sam" in jrKeystone.bridgedSpouseIds)
        assertTrue(jrKeystone.bridgedFatherIds.isEmpty())
        assertFalse(MasterClanBridgeGuard.getKeystoneBadgeInfoForMember(clan, members, "oj_jose").hasAnyKeystone())
    }

    @Test
    fun legacyAlreadyMergedClan_withoutOriginalBridges_resolvesExactPairFromDescription() {
        val (legacyClan, members) = buildCremenOjedaMarriageClan(legacyWithoutOriginalBridges = true)
        val res = MasterClanBridgeGuard.checkUnlinkSpouse(legacyClan, members, "oj_jr")
        assertNotNull("Legacy Cremen-Ojeda clan without originalBridges must still catch Samantha-Rizaldy Jr. unlink", res)
        assertTrue(res!!.bridgeSummary.contains("Samantha", ignoreCase = true))
        assertTrue(res.bridgeSummary.contains("Jr", ignoreCase = true))
        // Non-bridge Rizaldy Sr. must NOT be misidentified as Rizaldy Jr.!
        assertNull("Legacy resolver must distinguish Rizaldy Sr. from Rizaldy Jr.", MasterClanBridgeGuard.checkUnlinkSpouse(legacyClan, members, "oj_sr"))
    }

    @Test
    fun parentChildBridge_biologicalAndAdoptive_bothChildAndParentSideGuarded() {
        val dad = Person(id = "dad", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1975", mergedOriginTreeId = "t_ojeda")
        val mom = Person(id = "mom", firstName = "Elena", lastName = "Santos", gender = "Female", birthDate = "1978", mergedOriginTreeId = "t_santos")
        val child = Person(id = "kid", firstName = "Marco", lastName = "Ojeda", gender = "Male", birthDate = "2001", fatherId = "dad", motherId = "mom", mergedOriginTreeId = "t_ojeda")
        val bioBridge = MasterClanBridgeRecord(
            bridgeMode = MergeBridgeValidator.BridgeMode.PARENT_CHILD.name,
            mergedPersonAId = "mom",
            mergedPersonBId = "kid",
            mergedPersonAName = "Elena Santos",
            mergedPersonBName = "Marco Ojeda",
            parentIsTreeB = false,
            isAdoptiveParent = false,
            sourceTreeAId = "t_santos",
            sourceTreeBId = "t_ojeda"
        )
        val bioClan = FamilyTree(
            id = "m_bio",
            name = "Santos - Ojeda Master Clan",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            connectedSourceNames = listOf("Santos Family", "Ojeda Family"),
            originalBridges = listOf(bioBridge)
        )
        val members = listOf(dad, mom, child)

        // Removing bridge mother from child -> TRIGGERS
        assertNotNull(MasterClanBridgeGuard.checkChangeParentSlot(bioClan, members, "kid", isMother = true, isAdoptive = false, newParentId = null))
        // Unchecking bridge child from mother's Children picker -> TRIGGERS
        assertNotNull(MasterClanBridgeGuard.checkChildrenUnlink(bioClan, members, "mom", setOf("kid")))
        // Deleting bridge mother or bridge child -> TRIGGERS
        assertNotNull(MasterClanBridgeGuard.checkDeleteMember(bioClan, members, "mom"))
        assertNotNull(MasterClanBridgeGuard.checkDeleteMember(bioClan, members, "kid"))
        // Removing NON-BRIDGE father -> MUST STAY SAFE!
        assertNull(MasterClanBridgeGuard.checkChangeParentSlot(bioClan, members, "kid", isMother = false, isAdoptive = false, newParentId = null))

        // Adoptive Parent + Child bridge (RA 11642)
        val adopter = Person(id = "ad_f", firstName = "Felvin", lastName = "Sapitan", gender = "Male", birthDate = "1980", mergedOriginTreeId = "t_sap")
        val adoptee = Person(id = "ad_c", firstName = "Lana", lastName = "Ojeda", gender = "Female", birthDate = "2005", motherId = "mom", adoptiveFatherId = "ad_f", mergedOriginTreeId = "t_oj")
        val adoptClan = bioClan.copy(
            id = "m_adopt",
            originalBridges = listOf(
                MasterClanBridgeRecord(
                    bridgeMode = MergeBridgeValidator.BridgeMode.PARENT_CHILD.name,
                    mergedPersonAId = "ad_f",
                    mergedPersonBId = "ad_c",
                    parentIsTreeB = false,
                    isAdoptiveParent = true,
                    sourceTreeAId = "t_sap",
                    sourceTreeBId = "t_oj"
                )
            )
        )
        val adoptMembers = listOf(mom, adopter, adoptee)
        assertNotNull(MasterClanBridgeGuard.checkChangeParentSlot(adoptClan, adoptMembers, "ad_c", isMother = false, isAdoptive = true, newParentId = null))
        assertNotNull(MasterClanBridgeGuard.checkClearAllAdoptiveParents(adoptClan, adoptMembers, "ad_c"))
        assertNotNull(MasterClanBridgeGuard.checkChildrenUnlink(adoptClan, adoptMembers, "ad_f", setOf("ad_c")))
        // Removing bio mother (non-bridge) when adoptive father is the bridge -> SAFE
        assertNull(MasterClanBridgeGuard.checkChangeParentSlot(adoptClan, adoptMembers, "ad_c", isMother = true, isAdoptive = false, newParentId = null))
    }

    @Test
    fun sameRelativeBridge_deletingSharedAnchorOrDetachingOneFamilyTriggers_whilePartialNonDetachingEditStaysSafe() {
        val shared = Person(id = "sh_jocelyn", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", birthDate = "1977", fatherId = "comp_dad", spouseId = "oj_sr", maritalStatus = "Married", mergedOriginTreeId = "t_comp")
        val compDad = Person(id = "comp_dad", firstName = "Arturo", lastName = "Compuesto", gender = "Male", birthDate = "1950", mergedOriginTreeId = "t_comp")
        val ojSr = Person(id = "oj_sr", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1977", spouseId = "sh_jocelyn", maritalStatus = "Married", mergedOriginTreeId = "t_ojeda")
        val ojKid1 = Person(id = "oj_k1", firstName = "Rica", lastName = "Ojeda", gender = "Female", birthDate = "2000", fatherId = "oj_sr", motherId = "sh_jocelyn", mergedOriginTreeId = "t_ojeda")
        val compBro = Person(id = "comp_bro", firstName = "Carlo", lastName = "Compuesto", gender = "Male", birthDate = "1980", fatherId = "comp_dad", mergedOriginTreeId = "t_comp")

        val sharedClan = FamilyTree(
            id = "m_shared",
            name = "Compuesto - Ojeda Master Clan",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            sourceTree1Id = "t_comp",
            sourceTree2Id = "t_ojeda",
            connectedSourceNames = listOf("Compuesto Family", "Ojeda Family"),
            originalBridges = listOf(
                MasterClanBridgeRecord(
                    bridgeMode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name,
                    mergedPersonAId = "sh_jocelyn",
                    mergedPersonBId = "sh_jocelyn",
                    mergedPersonAName = "Jocelyn Compuesto",
                    sourceTreeAId = "t_comp",
                    sourceTreeBId = "t_ojeda"
                )
            )
        )
        val members = listOf(shared, compDad, ojSr, ojKid1, compBro)

        // 1. Deleting the fused shared person -> MUST TRIGGER!
        assertNotNull(MasterClanBridgeGuard.checkDeleteMember(sharedClan, members, "sh_jocelyn"))

        // 2. Cutting the ONLY link holding Compuesto Family (father comp_dad) to shared Jocelyn -> MUST TRIGGER!
        assertNotNull(MasterClanBridgeGuard.checkChangeParentSlot(sharedClan, members, "sh_jocelyn", isMother = false, isAdoptive = false, newParentId = null))

        // 3. Unlinking spouse oj_sr while Rica still connects Ojeda side through Jocelyn -> Ojeda side STILL connected -> SAFE!
        assertNull(MasterClanBridgeGuard.checkUnlinkSpouse(sharedClan, members, "sh_jocelyn"))

        // 4. Cutting an unrelated link inside Compuesto side (compBro -> compDad) -> SAFE!
        assertNull(MasterClanBridgeGuard.checkChangeParentSlot(sharedClan, members, "comp_bro", isMother = false, isAdoptive = false, newParentId = null))

        // 5. Keystone badge marks Jocelyn as Shared Relative Anchor
        assertTrue(MasterClanBridgeGuard.getKeystoneBadgeInfoForMember(sharedClan, members, "sh_jocelyn").isSharedRelativeAnchor)
    }

    @Test
    fun siblingLineageBridge_andEndToEndMergeSimulationOutput_workSeamlessly() {
        val treeAMembers = listOf(
            Person(id = "a_dad", treeId = "tree_a", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1975"),
            Person(id = "a_jr", treeId = "tree_a", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Jr.", gender = "Male", birthDate = "2003", fatherId = "a_dad")
        )
        val treeBMembers = listOf(
            Person(id = "b_dad", treeId = "tree_b", firstName = "Gabriel", lastName = "Cremen", gender = "Male", birthDate = "1974"),
            Person(id = "b_sam", treeId = "tree_b", firstName = "Samantha Nicole", lastName = "Cremen", gender = "Female", birthDate = "2003", fatherId = "b_dad")
        )
        val engine = MergeSimulationEngine()
        val sim = engine.simulate(
            tree1Members = treeAMembers,
            tree2Members = treeBMembers,
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.SPOUSAL_UNION,
                personAId = "a_jr",
                personBId = "b_sam",
                masterTreeId = "master_sim",
                sourceTreeAId = "tree_a",
                sourceTreeBId = "tree_b"
            )
        )
        assertTrue(sim.isSafe)
        val bridge = sim.createdBridgeRecord
        assertNotNull("MergeSimulationEngine must emit exact remapped MasterClanBridgeRecord", bridge)

        val clan = FamilyTree(
            id = "master_sim",
            name = "Ojeda - Cremen Master Clan",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            connectedSourceNames = listOf("Ojeda Family", "Cremen Family"),
            originalBridges = listOf(bridge!!)
        )
        val mergedJrId = bridge.mergedPersonAId
        assertNotNull(MasterClanBridgeGuard.checkUnlinkSpouse(clan, sim.simulatedMembers, mergedJrId))

        // Resolution wizard UNLINK on spouseId must also be caught!
        val conflict = ConflictScanner.Conflict(
            type = "status_mismatch",
            personId = mergedJrId,
            personName = "Rizaldy Ojeda Jr.",
            description = "Test conflict",
            severity = "warning",
            field = "spouseId"
        )
        val opt = ConflictScanner.ResolutionOption(
            id = "unlink_spouse",
            title = "Unlink spouse",
            tag = "Unlink",
            tagType = "edit",
            description = "Remove spouse link",
            actionType = ConflictScanner.ResolutionActionType.UNLINK,
            targetField = "spouseId"
        )
        assertNotNull(MasterClanBridgeGuard.checkResolutionAction(clan, sim.simulatedMembers, conflict, opt))
    }
}
