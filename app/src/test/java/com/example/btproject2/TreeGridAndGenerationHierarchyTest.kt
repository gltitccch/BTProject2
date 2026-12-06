package com.example.btproject2

import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.models.BugarinClanData
import com.example.btproject2.models.CustomBusOffset
import com.example.btproject2.models.CustomNodePosition
import com.example.btproject2.models.CustomTreeLayout
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeGridAndGenerationHierarchyTest {

    @Test
    fun bidirectionalHierarchy_unequalDepthMergedClans_alignsInLawParentsAndFullSiblings() {
        // Clan A (4 gens): A1 -> A2 -> A3(Augustine) -> A4(Leo)
        val arthur = Person(id = "arthur", firstName = "Arthur", lastName = "Russell", gender = "Male", birthDate = "1918-01-01", spouseId = "eleanor")
        val eleanor = Person(id = "eleanor", firstName = "Eleanor", lastName = "Ross", gender = "Female", birthDate = "1920-01-01", spouseId = "arthur")
        val george = Person(id = "george", firstName = "George", lastName = "Russell", gender = "Male", birthDate = "1948-01-01", fatherId = "arthur", motherId = "eleanor", spouseId = "margaret")
        val margaret = Person(id = "margaret", firstName = "Margaret", lastName = "Vance", gender = "Female", birthDate = "1950-01-01", spouseId = "george")
        val augustine = Person(id = "augustine", firstName = "Augustine", lastName = "Russell", gender = "Male", birthDate = "1982-01-01", fatherId = "george", motherId = "margaret", spouseId = "victoria")

        // Clan B (2-gen in-law Hayes family bridging into Gen 3 Augustine):
        // Walter & Clara (no parents) -> Victoria (spouse of Augustine) & Marvin (her brother) -> Lucas (Marvin's son)
        val walter = Person(id = "walter", firstName = "Walter", lastName = "Hayes", gender = "Male", birthDate = "1949-01-01", spouseId = "clara")
        val clara = Person(id = "clara", firstName = "Clara", lastName = "Santos", gender = "Female", birthDate = "1952-01-01", spouseId = "walter")
        val victoria = Person(id = "victoria", firstName = "Victoria", lastName = "Hayes", gender = "Female", birthDate = "1984-01-01", fatherId = "walter", motherId = "clara", spouseId = "augustine")
        val marvin = Person(id = "marvin", firstName = "Marvin", lastName = "Hayes", gender = "Male", birthDate = "1986-01-01", fatherId = "walter", motherId = "clara")
        val leo = Person(id = "leo", firstName = "Leo", lastName = "Russell", gender = "Male", birthDate = "2012-01-01", fatherId = "augustine", motherId = "victoria")
        val lucas = Person(id = "lucas", firstName = "Lucas", lastName = "Hayes", gender = "Male", birthDate = "2016-01-01", fatherId = "marvin")

        val all = listOf(arthur, eleanor, george, margaret, augustine, walter, clara, victoria, marvin, leo, lucas)
        val gen1 = GenerationHierarchyEngine.computeGenerations1Based(all)

        assertTrue(GenerationHierarchyEngine.validateHierarchy(all, gen1))
        assertEquals(1, gen1["arthur"])
        assertEquals(1, gen1["eleanor"])
        // CRITICAL: Walter & Clara must align to Gen 2 (peers of George & Margaret), NOT stranded on Gen 1!
        assertEquals(2, gen1["george"])
        assertEquals(2, gen1["margaret"])
        assertEquals(2, gen1["walter"])
        assertEquals(2, gen1["clara"])
        // CRITICAL: Full brother Marvin must stay on Gen 3 beside his sister Victoria!
        assertEquals(3, gen1["augustine"])
        assertEquals(3, gen1["victoria"])
        assertEquals(3, gen1["marvin"])
        // Gen 4 descendants (including Marvin's son Lucas!)
        assertEquals(4, gen1["leo"])
        assertEquals(4, gen1["lucas"])
    }

    @Test
    fun bidirectionalHierarchy_deepFiveGenMergedWithThreeGen_nephewNeverAboveAunt() {
        // 5-gen Clan A: a1 -> a2 -> a3 -> a4 -> a5
        val a1 = Person(id = "a1", firstName = "A1", gender = "Male")
        val a2 = Person(id = "a2", firstName = "A2", gender = "Male", fatherId = "a1")
        val a3 = Person(id = "a3", firstName = "A3", gender = "Male", fatherId = "a2")
        val a4 = Person(id = "a4", firstName = "A4", gender = "Male", fatherId = "a3")
        val a5 = Person(id = "a5", firstName = "A5", gender = "Male", fatherId = "a4", spouseId = "b2")

        // 3-gen Clan B: b1 -> (b2 bride, b2_bro) -> b3_nephew
        val b1 = Person(id = "b1", firstName = "B1", gender = "Male")
        val b2 = Person(id = "b2", firstName = "B2", gender = "Female", fatherId = "b1", spouseId = "a5")
        val b2Bro = Person(id = "b2_bro", firstName = "B2Bro", gender = "Male", fatherId = "b1")
        val b3Nephew = Person(id = "b3_nephew", firstName = "B3Nephew", gender = "Male", fatherId = "b2_bro")

        val all = listOf(a1, a2, a3, a4, a5, b1, b2, b2Bro, b3Nephew)
        val gen = GenerationHierarchyEngine.computeGenerations1Based(all)

        assertTrue(GenerationHierarchyEngine.validateHierarchy(all, gen))
        assertEquals(1, gen["a1"])
        assertEquals(4, gen["a4"])
        assertEquals("In-law father B1 must align with Gen 4 peer A4", 4, gen["b1"])
        assertEquals(5, gen["a5"])
        assertEquals(5, gen["b2"])
        assertEquals("Brother B2Bro must align with Gen 5 sister B2", 5, gen["b2_bro"])
        assertEquals("Nephew B3Nephew must sit on Gen 6 strictly below Aunt B2", 6, gen["b3_nephew"])
    }

    @Test
    fun generationHierarchy_12GenerationDynasty_andEraLabels_convergeCleanlyWithoutCap() {
        val dynasty = mutableListOf<Person>()
        for (i in 1..12) {
            val pid = "gen_$i"
            val spId = "sp_$i"
            val birthYear = 1790 + (i - 1) * 21
            val parentId = if (i > 1) "gen_${i - 1}" else null
            dynasty.add(
                Person(
                    id = pid,
                    firstName = "Ancestor$i",
                    lastName = "Lineage",
                    gender = "Male",
                    birthDate = "$birthYear-05-01",
                    fatherId = parentId,
                    spouseId = spId
                )
            )
            dynasty.add(
                Person(
                    id = spId,
                    firstName = "Spouse$i",
                    lastName = "Partner",
                    gender = "Female",
                    birthDate = "${birthYear + 2}-05-01",
                    spouseId = pid
                )
            )
        }

        val genMap = GenerationHierarchyEngine.computeGenerations1Based(dynasty)
        assertTrue(GenerationHierarchyEngine.validateHierarchy(dynasty, genMap))
        for (i in 1..12) {
            assertEquals("Gen $i chain member must sit on Gen $i", i, genMap["gen_$i"])
            assertEquals("Gen $i spouse must align on Gen $i", i, genMap["sp_$i"])
        }

        val eras = GenerationHierarchyEngine.computeGenerationEraLabels(dynasty, genMap)
        assertEquals(12, eras.size)
        assertEquals("1790s", eras[1])
        assertEquals("2020s", eras[12])

        val byId = dynasty.associateBy { it.id }
        val deepLeaf = byId["gen_12"]!!
        assertEquals(11, GenerationHierarchyEngine.computeUpwardAncestorDepth(deepLeaf, byId, maxDepth = 64))
    }

    @Test
    fun generationHierarchy_alignsSpousesFromMarriageRecordsOnly() {
        val root = Person(id = "r1", firstName = "Root")
        val hub = Person(
            id = "h1",
            firstName = "Hub",
            fatherId = "r1",
            marriageRecords = listOf(MarriageRecord(spouseId = "m_only", status = "Married"))
        )
        val mOnly = Person(
            id = "m_only",
            firstName = "RecordSpouse",
            marriageRecords = listOf(MarriageRecord(spouseId = "h1", status = "Married"))
        )
        val all = listOf(root, hub, mOnly)
        val gen = GenerationHierarchyEngine.computeGenerations1Based(all)

        assertEquals(1, gen["r1"])
        assertEquals(2, gen["h1"])
        assertEquals(2, gen["m_only"])
    }

    private fun assertZeroOverlapsAcrossAllRows(layout: TreeGridLayoutEngine.GridLayoutResult) {
        val grouped = layout.nodes.groupBy { it.genRow }
        grouped.forEach { (row, nodes) ->
            val sorted = nodes.sortedBy { it.colSlot }
            for (i in 1 until sorted.size) {
                val gap = sorted[i].colSlot - sorted[i - 1].colSlot
                assertTrue(
                    "Row $row nodes ${sorted[i - 1].person.firstName} (${sorted[i - 1].colSlot}) and " +
                        "${sorted[i].person.firstName} (${sorted[i].colSlot}) collided (gap=$gap)",
                    gap >= 0.95f
                )
            }
        }
    }

    @Test
    fun gridLayout_mergedRussellHayes_foldsAndUnfoldsInlineDirectlyOnAlignedGenRow() {
        val arthur = Person(id = "arthur", firstName = "Arthur", lastName = "Russell", gender = "Male", birthDate = "1918-01-01", isLiving = false, deathDate = "2003-01-01", spouseId = "eleanor")
        val eleanor = Person(id = "eleanor", firstName = "Eleanor", lastName = "Ross", gender = "Female", birthDate = "1920-01-01", isLiving = false, deathDate = "2005-01-01", spouseId = "arthur")
        val george = Person(id = "george", firstName = "George", lastName = "Russell", gender = "Male", birthDate = "1948-01-01", fatherId = "arthur", motherId = "eleanor", spouseId = "margaret")
        val margaret = Person(id = "margaret", firstName = "Margaret", lastName = "Vance", gender = "Female", birthDate = "1950-01-01", spouseId = "george")
        val steve = Person(id = "steve", firstName = "Steve", lastName = "Russell", gender = "Male", birthDate = "1975-01-01", fatherId = "george", motherId = "margaret", spouseId = "arham", formerSpouseIds = listOf("sammie"))
        val sammie = Person(id = "sammie", firstName = "Sammie", lastName = "Lim", gender = "Female", birthDate = "1977-01-01", spouseId = "steve")
        val arham = Person(id = "arham", firstName = "Arham", lastName = "Patel", gender = "Female", birthDate = "1978-01-01", spouseId = "steve")
        val william = Person(id = "william", firstName = "William", lastName = "Russell", gender = "Male", birthDate = "2001-01-01", fatherId = "steve", motherId = "sammie")
        val anna = Person(id = "anna", firstName = "Anna", lastName = "Russell", gender = "Female", birthDate = "2010-01-01", fatherId = "steve", motherId = "arham")
        val augustine = Person(id = "augustine", firstName = "Augustine", lastName = "Russell", gender = "Male", birthDate = "1982-01-01", fatherId = "george", motherId = "margaret", spouseId = "victoria")

        // Merged Hayes Clan bridging at Victoria (Gen 3) -> Walter & Clara must align strictly on Gen Row 1!
        val walter = Person(id = "walter", firstName = "Walter", lastName = "Hayes", gender = "Male", birthDate = "1949-01-01", isLiving = false, deathDate = "2021-01-01", spouseId = "clara")
        val clara = Person(id = "clara", firstName = "Clara", lastName = "Santos", gender = "Female", birthDate = "1952-01-01", spouseId = "walter")
        val victoria = Person(id = "victoria", firstName = "Victoria", lastName = "Hayes", gender = "Female", birthDate = "1984-01-01", fatherId = "walter", motherId = "clara", spouseId = "augustine")
        val marvin = Person(id = "marvin", firstName = "Marvin", lastName = "Hayes", gender = "Male", birthDate = "1986-01-01", fatherId = "walter", motherId = "clara")
        val leo = Person(id = "leo", firstName = "Leo", lastName = "Russell", gender = "Male", birthDate = "2012-01-01", fatherId = "augustine", motherId = "victoria")

        val all = listOf(arthur, eleanor, george, margaret, steve, sammie, arham, william, anna, augustine, walter, clara, victoria, marvin, leo)

        // 1. Default state: Hayes Clan stays tucked cleanly into Victoria's ↗ Clan Pill
        val foldedLayout = TreeGridLayoutEngine.computeLayout(all, unfoldedClanKeys = emptySet())
        assertZeroOverlapsAcrossAllRows(foldedLayout)
        val hayesKey = foldedLayout.clanKeysByBridgePerson["victoria"]
        assertNotNull("Victoria must expose merged Hayes Clan unfold pill", hayesKey)
        assertFalse("Walter is folded into pill by default", foldedLayout.nodeByPersonId.containsKey("walter"))
        val victoriaNode = foldedLayout.nodeByPersonId["victoria"]!!
        assertNotNull(victoriaNode.clanPill)
        assertFalse(victoriaNode.clanPill!!.isUnfolded)
        assertEquals(3, victoriaNode.clanPill!!.memberCount) // Walter, Clara, Marvin

        // Remarriage verification: William belongs to former union, Anna belongs to active union
        val formerUnion = foldedLayout.unions.first { it.kind == TreeGridLayoutEngine.UnionKind.ENDED && it.childIds.contains("william") }
        val activeUnion = foldedLayout.unions.first { it.unionKey.contains("__main") && it.childIds.contains("anna") }
        assertFalse(formerUnion.childIds.contains("anna"))
        assertFalse(activeUnion.childIds.contains("william"))

        // 2. Unfold ↗ Hayes Clan inline: Walter & Clara sit on Gen Row 1 beside George & Margaret, Marvin on Gen Row 2!
        val unfoldedLayout = TreeGridLayoutEngine.computeLayout(all, unfoldedClanKeys = setOf(hayesKey!!))
        assertZeroOverlapsAcrossAllRows(unfoldedLayout)
        val walterNode = unfoldedLayout.nodeByPersonId["walter"]!!
        val claraNode = unfoldedLayout.nodeByPersonId["clara"]!!
        val georgeNode = unfoldedLayout.nodeByPersonId["george"]!!
        val marvinNode = unfoldedLayout.nodeByPersonId["marvin"]!!
        assertEquals("Walter must align strictly on George's Gen Row 1", georgeNode.genRow, walterNode.genRow)
        assertEquals("Clara must align strictly on Gen Row 1", georgeNode.genRow, claraNode.genRow)
        assertEquals("Marvin must sit on Victoria's Gen Row 2", victoriaNode.genRow, marvinNode.genRow)
        assertEquals(1, unfoldedLayout.clanBoxes.size)

        // 3. Downward fold + Organize Grid custom horizontal nudge cannot cause overlap
        val organizedLayout = TreeGridLayoutEngine.computeLayout(
            persons = all,
            unfoldedClanKeys = setOf(hayesKey),
            customPositions = mapOf("george" to CustomNodePosition(colSlotOffset = 5.0f))
        )
        assertZeroOverlapsAcrossAllRows(organizedLayout)
    }

    @Test
    fun gridLayout_200MemberBugarinClan_zeroDoubleClaimsZeroOverlapsAndAutoRevealSearchWorks() {
        val members = BugarinClanData.createMembers(1_700_000_000_000L)
        assertTrue("BugarinClanData must contain >= 150 members", members.size >= 150)

        val initialFolded = TreeGridLayoutEngine.computeInitialFoldedUnions(members)
        assertTrue("200-member tree must fold distant side branches cleanly", initialFolded.isNotEmpty())

        val compactLayout = TreeGridLayoutEngine.computeLayout(
            persons = members,
            unfoldedClanKeys = emptySet(),
            foldedUnionIds = initialFolded
        )
        assertZeroOverlapsAcrossAllRows(compactLayout)
        assertTrue("Visible nodes should be compact instead of full 200-node flat ribbon", compactLayout.nodes.size < members.size)
        val bugarinGenMap = GenerationHierarchyEngine.computeGenerations1Based(members)
        val bugarinEras = GenerationHierarchyEngine.computeGenerationEraLabels(members, bugarinGenMap)
        assertEquals(
            "0-based row 0 era label must match 1-based Generation 1 era label",
            bugarinEras[1],
            compactLayout.generationEraLabels[0]
        )

        // Every visible person appears at most once (zero double-claiming across merged clans!)
        val seenIds = compactLayout.nodes.map { it.person.id }
        assertEquals("Every visible member must appear exactly once", seenIds.size, seenIds.distinct().size)

        // Full expanded check (ALL unions expanded AND ALL in-law clans unfolded simultaneously): ZERO overlaps!
        val fullLayout = TreeGridLayoutEngine.computeLayout(
            persons = members,
            unfoldedClanKeys = compactLayout.clanKeysByBridgePerson.values.toSet(),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = false
        )
        assertZeroOverlapsAcrossAllRows(fullLayout)
        val fullIds = fullLayout.nodes.map { it.person.id }
        assertEquals("Full 200-member layout must place each member at most once", fullIds.size, fullIds.distinct().size)

        // Search auto-reveal must reveal ANY member (including folded 6th gen descendants or in-laws!)
        val hiddenLeaf = members.last()
        val (revClans, revFolded) = TreeGridLayoutEngine.computeRevealStateForPerson(
            persons = members,
            targetPersonId = hiddenLeaf.id,
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = initialFolded
        )
        val revealedLayout = TreeGridLayoutEngine.computeLayout(
            persons = members,
            unfoldedClanKeys = revClans,
            foldedUnionIds = revFolded
        )
        assertZeroOverlapsAcrossAllRows(revealedLayout)
        assertTrue("Search reveal must make target ${hiddenLeaf.firstName} visible", revealedLayout.nodeByPersonId.containsKey(hiddenLeaf.id))
    }

    @Test
    fun customTreeLayout_firestoreMapRoundTrip_preservesOffsetDpAndAutoHealsLegacyZeroYBus() {
        val original = CustomTreeLayout(
            treeId = "tree_roundtrip",
            nodePositions = mapOf(
                "p1" to CustomNodePosition(x = 12f, y = 34f, colSlotOffset = 1.5f, lockedGenRow = 2)
            ),
            busOffsets = mapOf(
                "valid_bus" to CustomBusOffset(busId = "valid_bus", yBus = 340f, dropX = 210f, offsetDp = -12.5f),
                "corrupted_zero" to CustomBusOffset(busId = "corrupted_zero", yBus = 0f, dropX = 120f, offsetDp = null)
            ),
            updatedAt = 1_750_000_000L
        )
        val encoded = original.toFirestoreMap()
        assertFalse("Corrupted zero entry must not be persisted", (encoded["busOffsets"] as Map<*, *>).containsKey("corrupted_zero"))

        // Simulate legacy Firestore map with lowercased `ybus = 0.0` AND another valid legacy entry `ybus = 285.0`
        val rawFirestoreMap = mapOf(
            "treeId" to "tree_roundtrip",
            "updatedAt" to 1_750_000_000L,
            "nodePositions" to encoded["nodePositions"],
            "busOffsets" to mapOf(
                "valid_bus" to mapOf("busId" to "valid_bus", "yBus" to 340.0, "dropX" to 210.0, "offsetDp" to -12.5),
                "legacy_broken" to mapOf("busId" to "legacy_broken", "ybus" to 0.0, "dropX" to 180.0),
                "legacy_valid_px" to mapOf("busId" to "legacy_valid_px", "ybus" to 285.0)
            )
        )
        val decoded = CustomTreeLayout.fromFirestoreMap("tree_roundtrip", rawFirestoreMap)!!
        assertEquals(1.5f, decoded.nodePositions["p1"]?.colSlotOffset)
        assertEquals(2, decoded.nodePositions["p1"]?.lockedGenRow)
        assertNull("Legacy corrupted ybus=0 must auto-heal away on load", decoded.busOffsets["legacy_broken"])
        assertEquals(-12.5f, decoded.busOffsets["valid_bus"]?.offsetDp)
        assertEquals(285f, decoded.busOffsets["legacy_valid_px"]?.yBus)
    }

    @Test
    fun formerSpouseOuterWing_fiveWives_collapsedAndExpandedPagingAndQuickReveal() {
        val mb = Person(
            id = "mb", firstName = "Mariano", lastName = "Bugarin", gender = "Male",
            birthDate = "1922-01-01", isLiving = false, deathDate = "1998-01-01",
            spouseId = "rc", formerSpouseIds = listOf("w1", "w2", "w3", "w4")
        )
        val rc = Person(
            id = "rc", firstName = "Remedios", lastName = "Cruz", gender = "Female",
            birthDate = "1925-01-01", isLiving = false, deathDate = "2008-01-01", spouseId = "mb"
        )
        val w1 = Person(id = "w1", firstName = "Elena", lastName = "Reyes", gender = "Female", birthDate = "1924-01-01", isLiving = false, deathDate = "1980-01-01", maritalStatus = "Widowed")
        val w2 = Person(id = "w2", firstName = "Clara", lastName = "Mercado", gender = "Female", birthDate = "1926-01-01", isLiving = true, maritalStatus = "Annulled")
        val w3 = Person(id = "w3", firstName = "Rosa", lastName = "Diaz", gender = "Female", birthDate = "1920-01-01", isLiving = false, deathDate = "1944-01-01", maritalStatus = "Widowed")
        val w4 = Person(id = "w4", firstName = "Teresa", lastName = "Vega", gender = "Female", birthDate = "1923-01-01", isLiving = true, maritalStatus = "Annulled")

        val ib = Person(id = "ib", firstName = "Ignacio", lastName = "Bugarin", gender = "Male", birthDate = "1954-01-01", fatherId = "mb", motherId = "rc")
        val kb = Person(id = "kb", firstName = "Kenneth", lastName = "Bugarin", gender = "Male", birthDate = "1957-01-01", fatherId = "mb", motherId = "rc")
        val cW1 = Person(id = "c_w1", firstName = "Luisa", lastName = "Bugarin", gender = "Female", birthDate = "1947-01-01", fatherId = "mb", motherId = "w1")
        val cW3_1 = Person(id = "c_w3_1", firstName = "Tomas", lastName = "Bugarin", gender = "Male", birthDate = "1941-01-01", fatherId = "mb", motherId = "w3")
        val cW3_2 = Person(id = "c_w3_2", firstName = "Ana", lastName = "Bugarin", gender = "Female", birthDate = "1943-01-01", fatherId = "mb", motherId = "w3")
        val cW4 = Person(id = "c_w4", firstName = "Nora", lastName = "Bugarin", gender = "Female", birthDate = "1949-01-01", fatherId = "mb", motherId = "w4")

        val all = listOf(mb, rc, w1, w2, w3, w4, ib, kb, cW1, cW3_1, cW3_2, cW4)

        // 1. Collapsed default: keeps MB + RC compact in 2 slots with "4 Former Spouses" pill
        val collapsed = TreeGridLayoutEngine.computeLayout(
            persons = all,
            collapseFormerSpouseWings = true
        )
        assertZeroOverlapsAcrossAllRows(collapsed)
        val mbNodeC = collapsed.nodeByPersonId["mb"]!!
        val rcNodeC = collapsed.nodeByPersonId["rc"]!!
        assertEquals("Current couple must remain strictly adjacent when wing is collapsed", 1.0f, kotlin.math.abs(rcNodeC.colSlot - mbNodeC.colSlot), 0.01f)
        assertFalse(collapsed.nodeByPersonId.containsKey("w1"))
        assertFalse(collapsed.nodeByPersonId.containsKey("c_w3_2"))

        val wingC = collapsed.formerSpouseWings.first { it.hubPersonId == "mb" }
        assertFalse(wingC.isExpanded)
        assertEquals(4, wingC.entries.size)
        assertEquals("4 Former Spouses", wingC.collapsedLabel)
        assertEquals("Late Spouse", wingC.entries[0].smartLabel)
        assertEquals("Former Spouse", wingC.entries[1].smartLabel)
        assertEquals(2, wingC.entries[2].childCount)

        // 2. Expanded index 2 (Rosa D. with 2 half-siblings): opens single outer wing cleanly
        val expandedRosa = TreeGridLayoutEngine.computeLayout(
            persons = all,
            collapseFormerSpouseWings = true,
            expandedFormerWingHubIds = setOf("mb"),
            activeFormerIndexByHub = mapOf("mb" to 2)
        )
        assertZeroOverlapsAcrossAllRows(expandedRosa)
        val w3Node = expandedRosa.nodeByPersonId["w3"]!!
        val mbNodeE = expandedRosa.nodeByPersonId["mb"]!!
        val rcNodeE = expandedRosa.nodeByPersonId["rc"]!!
        assertTrue("Former spouse w3 must sit strictly outside MB (never between MB and RC)", w3Node.colSlot < mbNodeE.colSlot && mbNodeE.colSlot < rcNodeE.colSlot)
        assertFalse("Inactive former wives remain hidden", expandedRosa.nodeByPersonId.containsKey("w1"))
        assertTrue(expandedRosa.nodeByPersonId.containsKey("c_w3_1"))
        assertTrue(expandedRosa.nodeByPersonId.containsKey("c_w3_2"))
        val tCol = expandedRosa.nodeByPersonId["c_w3_1"]!!.colSlot
        val aCol = expandedRosa.nodeByPersonId["c_w3_2"]!!.colSlot
        val ibCol = expandedRosa.nodeByPersonId["ib"]!!.colSlot
        val kbCol = expandedRosa.nodeByPersonId["kb"]!!.colSlot
        assertTrue("Half-siblings must sit strictly left of current union children ($tCol < $aCol < $ibCol < $kbCol)", tCol < aCol && aCol < ibCol && ibCol < kbCol)

        // 3. Auto-reveal targets c_w3_2 -> opens MB wing directly to index 2!
        val reveal = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = all,
            targetPersonId = "c_w3_2",
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = emptySet()
        )
        assertTrue("c_w3_2 reveal must open MB's former-spouse wing", "mb" in reveal.expandedFormerWingHubIds)
        assertEquals("c_w3_2 reveal must select Rosa (index 2)", 2, reveal.activeFormerIndexByHub["mb"])
    }

    @Test
    fun singleParentChildInMarriedCouple_routesUnderSingleParentUnionNotMarriageHeart() {
        val mb = Person(id = "mb", firstName = "Mariano", lastName = "Bugarin", gender = "Male", birthDate = "1940-01-01", spouseId = "rc")
        val rc = Person(id = "rc", firstName = "Remedios", lastName = "Cruz", gender = "Female", birthDate = "1942-01-01", spouseId = "mb")
        val otherMom = Person(id = "other_mom", firstName = "Lydia", lastName = "Solis", gender = "Female", birthDate = "1943-01-01")

        val sharedKid = Person(id = "shared_kid", firstName = "Shared", lastName = "Bugarin", gender = "Male", birthDate = "1968-01-01", fatherId = "mb", motherId = "rc")
        val singleKid = Person(id = "single_kid", firstName = "Single", lastName = "Bugarin", gender = "Female", birthDate = "1964-01-01", fatherId = "mb", motherId = null)
        val otherKid = Person(id = "other_kid", firstName = "CoParented", lastName = "Bugarin", gender = "Male", birthDate = "1965-01-01", fatherId = "mb", motherId = "other_mom")

        val all = listOf(mb, rc, otherMom, sharedKid, singleKid, otherKid)
        val layout = TreeGridLayoutEngine.computeLayout(persons = all, collapseFormerSpouseWings = true)
        assertZeroOverlapsAcrossAllRows(layout)

        val mainUnion = layout.unions.first { it.unionKey.endsWith("__main") && it.leftPersonId == "mb" && it.rightPersonId == "rc" }
        assertEquals("Only shared_kid may hang from couple marriage heart", listOf("shared_kid"), mainUnion.childIds)

        val singleUnion = layout.unions.firstOrNull { it.unionKey.contains("__single__mb") && it.leftPersonId == "mb" && it.rightPersonId == "mb" }
        assertNotNull("Dedicated single-parent drop must exist for Mariano's solo unknown-mother child", singleUnion)
        assertTrue(singleUnion!!.childIds.contains("single_kid"))

        val unmarriedCoParent = layout.unmarriedCoParentUnions.firstOrNull {
            it.fatherId == "mb" && it.motherId == "other_mom" && it.childIds.contains("other_kid")
        }
        assertNotNull("Child with known unmarried co-parent Lydia must route via UnmarriedCoParentUnionSpec (NOT marriage heart!)", unmarriedCoParent)
        assertFalse("Marriage heart must NEVER contain other_kid", mainUnion.childIds.contains("other_kid"))
        val lydiaNode = layout.nodeByPersonId["other_mom"]!!
        val mbNode = layout.nodeByPersonId["mb"]!!
        val rcNode = layout.nodeByPersonId["rc"]!!
        assertTrue("Lydia sits cleanly on Mariano's outer LEFT without crossing Remedios", lydiaNode.colSlot < mbNode.colSlot && mbNode.colSlot < rcNode.colSlot)
    }

    @Test
    fun rowBumpEdgeCase_downwardRelaxationPreventsOrphanedChild() {
        // Bride's clan has 3 ancestor gens (g1 -> g2 -> g3 bride), while Groom (r1) sits at top ancestor row with pre-existing child_of_groom!
        val g1 = Person(id = "g1", firstName = "G1", gender = "Male")
        val g2 = Person(id = "g2", firstName = "G2", gender = "Male", fatherId = "g1")
        val bride = Person(id = "bride", firstName = "Bride", gender = "Female", fatherId = "g2", spouseId = "groom")
        val groom = Person(id = "groom", firstName = "Groom", gender = "Male", spouseId = "bride")
        val childOfGroom = Person(id = "child_of_groom", firstName = "GroomChild", gender = "Male", fatherId = "groom", motherId = "bride")

        val all = listOf(g1, g2, bride, groom, childOfGroom)
        val layout = TreeGridLayoutEngine.computeLayout(persons = all)
        assertZeroOverlapsAcrossAllRows(layout)

        val groomNode = layout.nodeByPersonId["groom"]!!
        val childNode = layout.nodeByPersonId["child_of_groom"]!!
        assertTrue("Child must be placed strictly below bumped parent row", childNode.genRow > groomNode.genRow)
        val groomUnion = layout.unions.firstOrNull { it.childIds.contains("child_of_groom") }
        assertNotNull("Child must remain claimed under groom's union (not orphaned)", groomUnion)
    }
}
