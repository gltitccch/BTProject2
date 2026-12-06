package com.example.btproject2

import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the Global Single-Source-of-Truth separation between:
 *  - Personal Family Trees (`enableMergedClanFolding = false`): all added relatives (including
 *    a married-in parent's birth family like Grace Vance's 3 relatives in Malone Family) render
 *    directly on the tree with ZERO "Open [Surname] Tree" pills, clan boxes, or Connected Clans UI.
 *  - Merged Clan Space (`enableMergedClanFolding = true`): married-in merged clans cleanly fold
 *    behind "Open [Surname] Tree (N)" pills and populate Connected Clans summaries.
 */
class PersonalVsMergedClanGatingTest {

    private fun maloneWithVanceBranch(): List<Person> = listOf(
        // Gen 1 — Malone founders
        Person(id = "arthur", firstName = "Arthur", lastName = "Malone", gender = "Male", birthDate = "1935", spouseId = "eleanor", isLiving = false),
        Person(id = "eleanor", firstName = "Eleanor", lastName = "Malone", gender = "Female", birthDate = "1938", spouseId = "arthur"),
        // Gen 1 — Grace Vance's birth parents (inside same tree)
        Person(id = "vance_dad", firstName = "Edward", lastName = "Vance", gender = "Male", birthDate = "1936", spouseId = "vance_mom"),
        Person(id = "vance_mom", firstName = "Clara", lastName = "Vance", gender = "Female", birthDate = "1939", spouseId = "vance_dad"),
        // Gen 2 — Robert Malone ♥ Grace Vance, Robert's Malone siblings, and Grace's Vance sibling
        Person(id = "elena", firstName = "Elena", lastName = "Malone", gender = "Female", birthDate = "1957", fatherId = "arthur", motherId = "eleanor"),
        Person(id = "mark", firstName = "Mark", lastName = "Malone", gender = "Male", birthDate = "1958", fatherId = "arthur", motherId = "eleanor"),
        Person(id = "robert", firstName = "Robert", lastName = "Malone", gender = "Male", birthDate = "1960", fatherId = "arthur", motherId = "eleanor", spouseId = "grace"),
        Person(id = "grace", firstName = "Grace", lastName = "Vance", gender = "Female", birthDate = "1963", deathDate = "2021-05-14", isLiving = false, fatherId = "vance_dad", motherId = "vance_mom", spouseId = "robert"),
        Person(id = "vance_sib", firstName = "Victor", lastName = "Vance", gender = "Male", birthDate = "1966", fatherId = "vance_dad", motherId = "vance_mom"),
        // Gen 3 — Karl Malone (focal user)
        Person(id = "karl", firstName = "Karl", lastName = "Malone", gender = "Male", birthDate = "1990", fatherId = "robert", motherId = "grace")
    )

    @Test
    fun personalTreeMode_showsMaternalParentsDirectlyWithZeroMergedClanChrome() {
        val family = maloneWithVanceBranch()
        val layout = TreeGridLayoutEngine.computeLayout(
            persons = family,
            autoCollapseUnclaimedInLaws = false,
            paginateUnfoldedClans = false,
            focalPersonId = "karl",
            enableMergedClanFolding = false
        )

        // All 8 relatives (including all 3 Vance relatives) must be directly visible
        val visibleIds = layout.nodes.map { it.person.id }.toSet()
        assertEquals(family.map { it.id }.toSet(), visibleIds)

        // ZERO "Open Vance Tree" pills, ZERO dashed clan boxes, ZERO connected clans strip, ZERO pagers
        assertTrue("Personal trees must never emit 'Open ... Tree' clan pills", layout.nodes.none { it.clanPill != null })
        assertTrue("Personal trees must never emit dashed clan boxes", layout.clanBoxes.isEmpty())
        assertTrue("Personal trees must never populate Connected Clans strip", layout.connectedClans.isEmpty())
        assertTrue("Personal trees must never emit clan pagination controls", layout.clanPaginationControls.isEmpty())

        // Zero node overlaps across every generation row
        layout.nodes.groupBy { it.genRow }.forEach { (row, rowNodes) ->
            val sorted = rowNodes.sortedBy { it.colSlot }
            for (i in 1 until sorted.size) {
                val gap = sorted[i].colSlot - sorted[i - 1].colSlot
                assertTrue("Row $row overlap between ${sorted[i - 1].person.id} and ${sorted[i].person.id}: gap=$gap", gap >= 0.95f)
            }
        }
    }

    @Test
    fun mergedClanSpaceMode_foldsVanceClanBehindOpenTreePillAndPopulatesConnectedClans() {
        val family = maloneWithVanceBranch()
        val layout = TreeGridLayoutEngine.computeLayout(
            persons = family,
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = "karl",
            enableMergedClanFolding = true
        )

        val graceNode = layout.nodeByPersonId["grace"]
        assertNotNull("Grace Vance must be visible as bridge person", graceNode)
        assertNotNull("Merged Clan Space must show 'Open Vance Tree' pill above Grace", graceNode!!.clanPill)
        assertEquals("Vance", graceNode.clanPill!!.surname)
        assertEquals(3, graceNode.clanPill!!.memberCount)
        assertEquals(false, graceNode.clanPill!!.isUnfolded)
        assertTrue("Merged Clan Space must populate Connected Clans switcher", layout.connectedClans.size >= 2)
    }
}
