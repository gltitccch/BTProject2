package com.example.btproject2

import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exhaustive geometry & zero-crossing proof suite for Industry-Standard Linked Reference Cards
 * (Ancestry / Family Echo / NSGC Clinical Pedigree standard) on complicated multi-generation
 * Pedigree Collapse and cross-generation co-parent family trees (Ojeda / Sapitan scenario).
 */
class LinkedReferenceZeroCrossingTest {

    private fun assertZeroVisualCardOverlapsIncludingLinkedRefs(layout: TreeGridLayoutEngine.GridLayoutResult) {
        data class CardSlot(val label: String, val genRow: Int, val colSlot: Float)

        val allCards = mutableListOf<CardSlot>()
        layout.nodes.forEach { n ->
            allCards.add(CardSlot("Node:${n.person.firstName}(${n.person.id})", n.genRow, n.colSlot))
        }
        layout.linkedReferenceNodes.forEach { lr ->
            allCards.add(CardSlot("Ref:${lr.originPersonId}->${lr.anchorParentId}", lr.genRow, lr.colSlot))
        }

        allCards.groupBy { it.genRow }.forEach { (row, cards) ->
            val sorted = cards.sortedBy { it.colSlot }
            for (i in 1 until sorted.size) {
                val gap = sorted[i].colSlot - sorted[i - 1].colSlot
                assertTrue(
                    "Row $row overlap between ${sorted[i - 1].label} (${sorted[i - 1].colSlot}) " +
                        "and ${sorted[i].label} (${sorted[i].colSlot}), gap=$gap",
                    gap >= 0.95f
                )
            }
        }
    }

    @Test
    fun ojedaSapitanComplicatedTree_upgradesCrossGenLinksToZeroCrossingLinkedRefs() {
        val ro = Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", spouseId = "jsc")
        val jsc = Person(id = "jsc", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", spouseId = "ro")

        // Gen 2: Juante (Half-Brother), Rizaldy Jr. ♥ Daniella, and Felix Sapitan ♥ Rica (daughter of RO ♥ JSC!)
        val jco = Person(id = "jco", firstName = "Juante", lastName = "Ojeda", gender = "Male", fatherId = "ro", motherId = "jsc")
        val rco = Person(id = "rco", firstName = "Rizaldy", lastName = "Ojeda Jr.", gender = "Male", fatherId = "ro", motherId = "jsc", spouseId = "dan")
        val dan = Person(id = "dan", firstName = "Daniella", lastName = "Tuazon", gender = "Female", spouseId = "rco")
        val rica = Person(id = "rica", firstName = "Rica", lastName = "Ojeda", gender = "Female", fatherId = "ro", motherId = "jsc", spouseId = "fs")
        val fs = Person(id = "fs", firstName = "Felix", lastName = "Sapitan", gender = "Male", spouseId = "rica")

        // Gen 3: Poe (cross-gen child of FS Gen2 + JSC Gen1!), Jake & Felix Jr. (kids of FS ♥ Rica),
        // John Michael (JP, son of RCO), Pieri (PDO, daughter of RCO ♥ Daniella)
        val pcs = Person(id = "pcs", firstName = "Poe", lastName = "Sapitan", gender = "Female", fatherId = "fs", motherId = "jsc")
        val js = Person(id = "js", firstName = "Jake", lastName = "Sapitan", gender = "Male", fatherId = "fs", motherId = "rica")
        val fos = Person(id = "fos", firstName = "Felix Jr.", lastName = "Sapitan", gender = "Male", fatherId = "fs", motherId = "rica")
        val jp = Person(id = "jp", firstName = "John Michael", lastName = "Ojeda", gender = "Male", fatherId = "rco")
        val pdo = Person(id = "pdo", firstName = "Pieri", lastName = "Ojeda", gender = "Female", fatherId = "rco", motherId = "dan")

        // Gen 4: TWO Pedigree Collapse cross-generation children!
        val dcp = Person(
            id = "dcp", firstName = "Dinis", lastName = "Populetion", gender = "Male",
            fatherId = "jp", motherId = "jsc", isVerifiedConsanguineousBirth = true
        )
        val soo = Person(
            id = "soo", firstName = "Select", lastName = "Ojeda", gender = "Male",
            fatherId = "ro", motherId = "pdo", isVerifiedConsanguineousBirth = true
        )

        val family = listOf(ro, jsc, jco, rco, dan, rica, fs, pcs, js, fos, jp, pdo, dcp, soo)
        val layout = TreeGridLayoutEngine.computeLayout(family)

        // 1. ZERO visual overlaps across ALL real nodes AND ALL Linked Reference Cards!
        assertZeroVisualCardOverlapsIncludingLinkedRefs(layout)

        // 2. True lineal Pedigree Collapse cross-gen unions (JP+JSC -> DCP, RO+PDO -> SOO) stay Linked Reference Cards,
        //    while non-lineal married-in Felix (FS) + JSC -> PCS upgrades to Adaptive Direction D (FS beside JSC,
        //    PCS on Rica's Gen 2 row, and intact Partner Reference Card `FS · ↗ G1` beside interior Rica!)
        val dcpRef = layout.linkedReferenceNodes.firstOrNull { it.anchorParentId == "jp" && it.originPersonId == "jsc" }
        val sooRef = layout.linkedReferenceNodes.firstOrNull { it.anchorParentId == "pdo" && it.originPersonId == "ro" }
        val fsPartnerRef = layout.linkedReferenceNodes.firstOrNull { it.anchorParentId == "rica" && it.originPersonId == "fs" }

        assertNotNull("JSC Linked Reference Card must sit beside JP for DCP", dcpRef)
        assertNotNull("RO Linked Reference Card must sit beside PDO for SOO", sooRef)
        assertNotNull("Dense multi-branch tree must place intact FS Partner Reference Card beside Rica", fsPartnerRef)
        assertEquals("PCS must sit on exact same bloodline row as Rica (Gen 2)", layout.nodeByPersonId["rica"]!!.genRow, layout.nodeByPersonId["pcs"]!!.genRow)

        assertTrue("DCP linked ref must be marked consanguineous (NSGC ══)", dcpRef!!.isConsanguineous)
        assertTrue("SOO linked ref must be marked consanguineous (NSGC ══)", sooRef!!.isConsanguineous)
        assertTrue("FS Partner Reference beside Rica must be flagged as partner marriage ref", fsPartnerRef!!.isPartnerMarriageRef)
        assertFalse("FS Partner Reference must not be consanguineous", fsPartnerRef.isConsanguineous)

        assertEquals("Origin generation for JSC must be Gen 1", 1, dcpRef.originGenNumber)
        assertEquals("Origin generation for RO must be Gen 1", 1, sooRef.originGenNumber)
        assertEquals("JSC should report 1 linked branch (DCP; PCS is now side-by-side via Direction D!)", 1, layout.linkedRefCountByOriginId["jsc"])
        assertEquals("RO should report 1 linked branch", 1, layout.linkedRefCountByOriginId["ro"])
        assertEquals("FS should report 1 linked partner branch (beside Rica)", 1, layout.linkedRefCountByOriginId["fs"])

        // 3. ZERO unlinked cross-generation crossing wires remain!
        assertTrue(
            "All consanguineous cross-gen unions must point to their LinkedReferenceNode",
            layout.consanguineousUnions.all { it.linkedRefId != null }
        )
        assertTrue(
            "All cross-gen secondary bio edges must point to their LinkedReferenceNode",
            layout.secondaryBioParentEdges.all { it.linkedRefId != null }
        )

        // 4. Adding a 2nd Pedigree Collapse child to PDO + RO reuses ONE LinkedReferenceNode with ZERO overlaps!
        val soo2 = Person(
            id = "soo2", firstName = "Second", lastName = "Ojeda", gender = "Female",
            fatherId = "ro", motherId = "pdo", isVerifiedConsanguineousBirth = true
        )
        val layoutWithTwo = TreeGridLayoutEngine.computeLayout(family + soo2)
        assertZeroVisualCardOverlapsIncludingLinkedRefs(layoutWithTwo)
        val sharedSooRef = layoutWithTwo.linkedReferenceNodes.filter { it.anchorParentId == "pdo" && it.originPersonId == "ro" }
        assertEquals("Two shared children must reuse ONE single RO reference card", 1, sharedSooRef.size)
        assertEquals(setOf("soo", "soo2"), sharedSooRef.first().childIds.toSet())
    }

    @Test
    fun naturallyAdjacentSameGenSiblings_connectDirectlyWithoutRedundantRefCard() {
        val dad = Person(id = "dad", firstName = "Luis", lastName = "Cruz", gender = "Male", spouseId = "mom")
        val mom = Person(id = "mom", firstName = "Ana", lastName = "Cruz", gender = "Female", spouseId = "dad")
        val bro = Person(id = "bro", firstName = "Carlos", lastName = "Cruz", gender = "Male", fatherId = "dad", motherId = "mom")
        val sis = Person(id = "sis", firstName = "Clara", lastName = "Cruz", gender = "Female", fatherId = "dad", motherId = "mom")
        val kid = Person(
            id = "kid", firstName = "Baby", lastName = "Cruz", gender = "Male",
            fatherId = "bro", motherId = "sis", isVerifiedConsanguineousBirth = true
        )

        val layout = TreeGridLayoutEngine.computeLayout(listOf(dad, mom, bro, sis, kid))
        assertZeroVisualCardOverlapsIncludingLinkedRefs(layout)
        assertTrue(
            "Naturally adjacent single siblings should connect directly via ══ with no redundant ref card",
            layout.linkedReferenceNodes.isEmpty()
        )
        assertTrue(layout.consanguineousUnions.any { it.childId == "kid" && it.linkedRefId == null })
    }

    @Test
    fun realWorldUnmarriedOjedaSapitan_appliesAdaptiveDirectionD_prependsFsDadAboveFs_zeroJscClones() {
        // EXACT reproduction of the real-world Firestore Ojeda/Sapitan tree where Felvin Sapitan and
        // Rica C. Ojeda are UNMARRIED CO-PARENTS (spouseId = null), Felvin also shares Poe with
        // Gen 1 Jocelyn S. Compuesto, Felvin has his own outside father Roberto Sapitan Sr.,
        // Felvin has a solo child DS, Rica has a sole daughter Lana, and Felvin legally adopted Lana (RA 11642)!
        val ro = Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", spouseId = "jsc")
        val jsc = Person(id = "jsc", firstName = "Jocelyn S.", lastName = "Compuesto", gender = "Female", spouseId = "ro")
        val fsDad = Person(id = "fs_dad", firstName = "Roberto", lastName = "Sapitan Sr.", gender = "Male")

        val rica = Person(id = "rica", firstName = "Rica C.", lastName = "Ojeda", gender = "Female", fatherId = "ro", motherId = "jsc")
        val felvin = Person(id = "fs", firstName = "Felvin", lastName = "Sapitan", gender = "Male", fatherId = "fs_dad")

        val ds = Person(id = "ds", firstName = "D.", lastName = "Sapitan", gender = "Male", fatherId = "fs")
        val poe = Person(id = "poe", firstName = "Poe", lastName = "Sapitan", gender = "Male", fatherId = "fs", motherId = "jsc")
        val fos = Person(id = "fos", firstName = "Felvin O.", lastName = "Sapitan", gender = "Male", fatherId = "fs", motherId = "rica")
        val sarah = Person(id = "so", firstName = "Sarah", lastName = "Ojeda", gender = "Female", fatherId = "fs", motherId = "rica")
        val lana = Person(
            id = "los", firstName = "Lana O.", lastName = "Sapitan", gender = "Female",
            motherId = "rica", adoptiveFatherId = "fs"
        )

        val family = listOf(ro, jsc, fsDad, rica, felvin, ds, poe, fos, sarah, lana)
        val layout = TreeGridLayoutEngine.computeLayout(family, autoCollapseUnclaimedInLaws = false)

        // 1. ZERO card overlaps across every real node AND every Linked Reference Card
        assertZeroVisualCardOverlapsIncludingLinkedRefs(layout)

        // 2. Adaptive Direction D: Roberto Sapitan Sr. prepends cleanly ABOVE Felvin (row 0),
        //    Felvin sits side-by-side with Jocelyn S. (row 1), Poe & Rica sit on exact same bloodline row (row 2),
        //    and ZERO Jocelyn S. clones are spawned!
        assertEquals("Roberto Sapitan Sr. prepends cleanly to row 0 above Felvin", 0, layout.nodeByPersonId["fs_dad"]!!.genRow)
        assertEquals("Felvin anchors side-by-side with Jocelyn S. on row 1", 1, layout.nodeByPersonId["fs"]!!.genRow)
        assertEquals("Jocelyn S. sits on row 1", 1, layout.nodeByPersonId["jsc"]!!.genRow)
        assertEquals("Poe sits on exact same bloodline row as Rica (row 2)", layout.nodeByPersonId["rica"]!!.genRow, layout.nodeByPersonId["poe"]!!.genRow)
        assertTrue("ZERO Jocelyn S. clones should be spawned", layout.linkedReferenceNodes.none { it.originPersonId == "jsc" })
    }

    @Test
    fun unmarriedAnchorWithLinealCrossGenLinkedRef_placesLinkedRefOnOuterSideAwayFromUnmarriedPartner() {
        // Dense multi-branch tree where Rica (Gen 2) is an unmarried co-parent with Felvin (Gen 2) AND
        // ALSO has a true lineal pedigree-collapse child with her own biological father RO (Gen 1) ->
        // proves RO's Linked Reference Card sits strictly on Rica's OUTER edge away from Felvin!
        val ro = Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", spouseId = "jsc")
        val jsc = Person(id = "jsc", firstName = "Jocelyn S.", lastName = "Compuesto", gender = "Female", spouseId = "ro")
        val bro1 = Person(id = "b1", firstName = "Bro1", lastName = "Ojeda", gender = "Male", fatherId = "ro", motherId = "jsc")
        val bro2 = Person(id = "b2", firstName = "Bro2", lastName = "Ojeda", gender = "Male", fatherId = "ro", motherId = "jsc")
        val rica = Person(id = "rica", firstName = "Rica C.", lastName = "Ojeda", gender = "Female", fatherId = "ro", motherId = "jsc")
        val felvin = Person(id = "fs", firstName = "Felvin", lastName = "Sapitan", gender = "Male")
        val fos = Person(id = "fos", firstName = "Felvin O.", lastName = "Sapitan", gender = "Male", fatherId = "fs", motherId = "rica")
        val sarah = Person(id = "so", firstName = "Sarah", lastName = "Ojeda", gender = "Female", fatherId = "fs", motherId = "rica")
        val solo = Person(id = "solo", firstName = "Solo", lastName = "Ojeda", gender = "Female", motherId = "rica")
        val pc = Person(id = "pc", firstName = "PC", lastName = "Ojeda", gender = "Male", fatherId = "ro", motherId = "rica", isVerifiedConsanguineousBirth = true)
        val extra1 = Person(id = "e1", firstName = "E1", lastName = "Ojeda", gender = "Male", fatherId = "b1")
        val extra2 = Person(id = "e2", firstName = "E2", lastName = "Ojeda", gender = "Female", fatherId = "b2")

        val layout = TreeGridLayoutEngine.computeLayout(listOf(ro, jsc, bro1, bro2, rica, felvin, fos, sarah, solo, pc, extra1, extra2))
        assertZeroVisualCardOverlapsIncludingLinkedRefs(layout)

        val ricaNode = layout.nodeByPersonId["rica"]!!
        val felvinNode = layout.nodeByPersonId["fs"]!!
        val roRef = layout.linkedReferenceNodes.firstOrNull { it.anchorParentId == "rica" && it.originPersonId == "ro" }
        assertNotNull("RO Linked Reference Card must sit beside Rica in dense multi-branch tree", roRef)
        val pairMin = minOf(ricaNode.colSlot, felvinNode.colSlot)
        val pairMax = maxOf(ricaNode.colSlot, felvinNode.colSlot)
        assertTrue(
            "RO Linked Reference Card (${roRef!!.colSlot}) must NOT wedge between unmarried co-parents Rica & Felvin [$pairMin..$pairMax]",
            roRef.colSlot < pairMin || roRef.colSlot > pairMax
        )
        assertTrue("Outer Linked Ref colSlot (${roRef.colSlot}) must stay >= 0.45f inside canvas", roRef.colSlot >= 0.45f)
    }
}
