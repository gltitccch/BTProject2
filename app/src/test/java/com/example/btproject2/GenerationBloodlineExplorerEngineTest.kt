package com.example.btproject2

import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TraceDirection
import com.example.btproject2.engine.RelationshipExplainer
import com.example.btproject2.models.Person
import org.junit.Assert.*
import org.junit.Test

class GenerationBloodlineExplorerEngineTest {

    private fun buildOjeda24PersonClan(): List<Person> {
        // Deliberately return in scrambled order (simulating real Firestore creation timestamps)
        // to prove canonical branch ordering produces clean, non-overlapping tree layouts!
        return listOf(
            Person(id = "zoe", firstName = "Zoe", lastName = "Ojeda", gender = "Female", fatherId = "xavier", motherId = "grace"),
            Person(id = "paolo", firstName = "Paolo", middleName = "Lim", lastName = "Ojeda", gender = "Male", fatherId = "andres", motherId = "camille"),
            Person(id = "carlos", firstName = "Carlos", lastName = "Ojeda", gender = "Male", fatherId = "rizaldy", motherId = "elena", spouseId = "lorna"),
            Person(id = "marisol", firstName = "Marisol", lastName = "Cruz-Ojeda", gender = "Female", spouseId = "arturo"),
            Person(id = "fiona", firstName = "Fiona", lastName = "Tan", gender = "Female", fatherId = "marco", motherId = "alicia"),
            Person(id = "rizaldy", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Sr.", gender = "Male", spouseId = "elena"),
            Person(id = "elena", firstName = "Elena", lastName = "Santos-Ojeda", gender = "Female", spouseId = "rizaldy"),
            Person(id = "arturo", firstName = "Arturo", lastName = "Ojeda", gender = "Male", fatherId = "rizaldy", motherId = "elena", spouseId = "marisol"),
            Person(id = "belen", firstName = "Belen", lastName = "Ojeda", gender = "Female", fatherId = "rizaldy", motherId = "elena"),
            Person(id = "lorna", firstName = "Lorna", lastName = "Reyes-Ojeda", gender = "Female", spouseId = "carlos"),
            Person(id = "roberto", firstName = "Roberto", lastName = "Bautista", gender = "Male", spouseId = "teresita"),
            Person(id = "teresita", firstName = "Teresita", lastName = "Diaz-Bautista", gender = "Female", spouseId = "roberto"),
            Person(id = "andres", firstName = "Andres", lastName = "Ojeda", gender = "Male", fatherId = "arturo", motherId = "marisol", spouseId = "camille"),
            Person(id = "camille", firstName = "Camille", lastName = "Lim-Ojeda", gender = "Female", spouseId = "andres"),
            Person(id = "alicia", firstName = "Alicia", lastName = "Ojeda-Tan", gender = "Female", fatherId = "arturo", motherId = "marisol", spouseId = "marco"),
            Person(id = "marco", firstName = "Marco", lastName = "Tan", gender = "Male", spouseId = "alicia"),
            Person(id = "xavier", firstName = "Xavier", lastName = "Ojeda", gender = "Male", fatherId = "carlos", motherId = "lorna", spouseId = "grace"),
            Person(id = "grace", firstName = "Grace", lastName = "Bautista-Ojeda", gender = "Female", fatherId = "roberto", motherId = "teresita", spouseId = "xavier"),
            Person(id = "danica", firstName = "Danica", lastName = "Ojeda", gender = "Female", fatherId = "andres", motherId = "camille"),
            Person(id = "enzo", firstName = "Enzo", lastName = "Ojeda", gender = "Male", fatherId = "andres", motherId = "camille"),
            Person(id = "gabriel", firstName = "Gabriel", lastName = "Tan", gender = "Male", fatherId = "marco", motherId = "alicia"),
            Person(id = "sofia", firstName = "Sofia", lastName = "Ojeda", gender = "Female", fatherId = "xavier", motherId = "grace"),
            Person(id = "tomas", firstName = "Tomas", lastName = "Ojeda", gender = "Male", fatherId = "xavier", motherId = "grace"),
            Person(id = "yvette", firstName = "Yvette", lastName = "Ojeda", gender = "Female", fatherId = "xavier", motherId = "grace")
        )
    }

    private fun assertZeroLayoutOverlaps(state: GenerationBloodlineExplorerEngine.GenerationExplorerState) {
        val byGen = state.nodes.groupBy { it.treeGen }
        for ((gen, row) in byGen) {
            val sorted = row.sortedBy { it.x }
            for (i in 1 until sorted.size) {
                val left = sorted[i - 1]
                val right = sorted[i]
                val dx = right.x - left.x
                val isCouple = state.coupleBars.any {
                    (it.leftId == left.person.id && it.rightId == right.person.id) ||
                        (it.leftId == right.person.id && it.rightId == left.person.id)
                }
                val minAllowed = if (isCouple) 80f else 100f
                assertTrue(
                    "Overlap on Gen $gen between ${left.person.id} and ${right.person.id}: dx=$dx < $minAllowed",
                    dx >= minAllowed
                )
            }
        }
    }

    @Test
    fun `tomas upward 4th gen lights ALL 20 blood relatives including mother and full sisters with zero in-laws`() {
        val clan = buildOjeda24PersonClan()
        val st = GenerationBloodlineExplorerEngine.buildState(clan, "tomas", TraceDirection.ASCENDANTS, 4, null)!!

        assertEquals(TraceDirection.ASCENDANTS, st.direction)
        assertFalse("Gen 4 child has no descendants", st.availability.hasDescendants)
        assertTrue(st.availability.hasAscendants)
        assertEquals(21, st.visibleIds.size)
        assertEquals(20, st.allBloodIds.size)

        // Full Sisters & Mother & Maternal Grandparents MUST ALL BE ACTIVE (not dimmed!)
        for (mustBeLit in listOf(
            "tomas", "xavier", "grace", "sofia", "yvette", "zoe",
            "carlos", "lorna", "roberto", "teresita",
            "rizaldy", "elena", "arturo", "belen", "andres", "alicia",
            "paolo", "danica", "enzo", "fiona", "gabriel"
        )) {
            assertTrue("Expected $mustBeLit visible", st.visibleIds.contains(mustBeLit))
            assertTrue("Expected $mustBeLit actively lit in ALL mode", st.activeNodeIds.contains(mustBeLit))
        }

        // 0% Blood In-Laws MUST BE HIDDEN!
        for (inLaw in listOf("marisol", "camille", "marco")) {
            assertFalse("0% in-law $inLaw must not appear on Tomas's bloodline map", st.visibleIds.contains(inLaw))
        }

        assertZeroLayoutOverlaps(st)
    }

    @Test
    fun `tomas upward 4th gen focused on full sister sofia dims all other 17 blood relatives`() {
        val clan = buildOjeda24PersonClan()
        val st = GenerationBloodlineExplorerEngine.buildState(clan, "tomas", TraceDirection.ASCENDANTS, 4, "sofia")!!

        assertEquals("sofia", st.focusedTargetId)
        assertEquals(setOf("tomas", "xavier", "grace", "sofia"), st.activeNodeIds)
        assertEquals("50%", st.focusedSummary?.percentageLabel)
        assertEquals("2nd Degree", st.focusedSummary?.degreeLabel)
        assertEquals("Full Sister", st.focusedSummary?.shortRoleOfTarget)
        assertEquals("Tomas is Sofia's Brother · Sofia is Tomas's Sister", st.focusedSummary?.twoWayRole)
        assertTrue(st.focusedSummary?.isMarriageProhibited == true)

        // All other visible relatives stay visible but dimmed (isActive == false)
        assertFalse(st.nodesById["yvette"]!!.isActive)
        assertFalse(st.nodesById["paolo"]!!.isActive)
        assertFalse(st.nodesById["rizaldy"]!!.isActive)
        assertZeroLayoutOverlaps(st)
    }

    @Test
    fun `paolo upward 2nd gen shows parents siblings and helpful 3rd gen hint`() {
        val clan = buildOjeda24PersonClan()
        val st = GenerationBloodlineExplorerEngine.buildState(clan, "paolo", TraceDirection.ASCENDANTS, 2, null)!!

        assertEquals(setOf("paolo", "andres", "camille", "danica", "enzo"), st.visibleIds)
        assertEquals(4, st.allBloodIds.size)
        assertNotNull("2nd Gen should show clear hint for 3rd Gen aunts/uncles", st.secondGenHint)
        assertFalse("Aunt Alicia must wait for 3rd Gen grandparent bridge", st.visibleIds.contains("alicia"))
        assertZeroLayoutOverlaps(st)
    }

    @Test
    fun `paolo upward 3rd gen unlocks grandparents aunt alicia and 1st cousins while hiding in-law marco`() {
        val clan = buildOjeda24PersonClan()
        val st = GenerationBloodlineExplorerEngine.buildState(clan, "paolo", TraceDirection.ASCENDANTS, 3, null)!!

        assertEquals(
            setOf("paolo", "andres", "camille", "danica", "enzo", "arturo", "marisol", "alicia", "fiona", "gabriel"),
            st.visibleIds
        )
        assertFalse("Aunt Alicia's husband Marco (0% blood) must be hidden", st.visibleIds.contains("marco"))
        assertEquals(9, st.allBloodIds.size)
        assertEquals(10, st.activeNodeIds.size) // Paolo + all 9 blood relatives lit!
        assertZeroLayoutOverlaps(st)
    }

    @Test
    fun `paolo upward 4th gen hides all 5 zero-percent in-laws and formats natural roles cleanly`() {
        val clan = buildOjeda24PersonClan()
        val stAll = GenerationBloodlineExplorerEngine.buildState(clan, "paolo", TraceDirection.ASCENDANTS, 4, null)!!
        assertEquals(19, stAll.visibleIds.size)
        assertEquals(18, stAll.allBloodIds.size)
        for (inLaw in listOf("marco", "lorna", "grace", "roberto", "teresita")) {
            assertFalse("0% in-law $inLaw must be hidden for Paolo", stAll.visibleIds.contains(inLaw))
        }
        assertZeroLayoutOverlaps(stAll)

        // Focus Great-Uncle Carlos: dual-parent peak Rizaldy & Elena both lit via ♥ stem!
        val stCarlos = GenerationBloodlineExplorerEngine.buildState(clan, "paolo", TraceDirection.ASCENDANTS, 4, "carlos")!!
        assertEquals(setOf("paolo", "andres", "arturo", "rizaldy", "elena", "carlos"), stCarlos.activeNodeIds)
        assertEquals("Paolo is Carlos's Grandnephew · Carlos is Paolo's Great-Uncle", stCarlos.focusedSummary?.twoWayRole)
        assertEquals("12.5%", stCarlos.focusedSummary?.percentageLabel)
        assertEquals("4th Degree", stCarlos.focusedSummary?.degreeLabel)
        assertTrue(stCarlos.focusedSummary?.isMarriageProhibited == true)
        assertTrue(
            "Dual-parent peak Rizaldy & Elena must deduplicate into couple stem lighting partner",
            stCarlos.animatedEdges.any { !it.isDownward && it.useCoupleCenter && it.partnerToLightId != null }
        )

        // Focus 1st Cousin Once Removed Xavier: clean grammar (NO "Removeds"!)
        val stXavier = GenerationBloodlineExplorerEngine.buildState(clan, "paolo", TraceDirection.ASCENDANTS, 4, "xavier")!!
        assertEquals("Paolo and Xavier are First Cousins Once Removed", stXavier.focusedSummary?.twoWayRole)
        assertEquals("6.25%", stXavier.focusedSummary?.percentageLabel)
        assertEquals("5th Degree", stXavier.focusedSummary?.degreeLabel)
        assertFalse("5th degree beyond 4th-degree marriage ban", stXavier.focusedSummary?.isMarriageProhibited == true)
    }

    @Test
    fun `rizaldy downward 3rd and 4th gen keep childless belen lit and hide all descendant spouses`() {
        val clan = buildOjeda24PersonClan()
        val st3 = GenerationBloodlineExplorerEngine.buildState(clan, "rizaldy", TraceDirection.DESCENDANTS, 3, null)!!
        assertEquals(TraceDirection.DESCENDANTS, st3.direction)
        assertTrue("Childless daughter Belen must stay actively lit in ALL mode", st3.activeNodeIds.contains("belen"))
        assertTrue("Spouse Elena shown softly dimmed as co-parent", st3.nodesById["elena"]!!.isCoParentSpouse)
        assertFalse("Spouse Elena is 0% blood to Rizaldy so stays softly dimmed", st3.nodesById["elena"]!!.isActive)
        for (inLaw in listOf("marisol", "lorna", "camille", "marco", "grace")) {
            assertFalse("Descendant spouse $inLaw must be hidden", st3.visibleIds.contains(inLaw))
        }
        assertZeroLayoutOverlaps(st3)

        // Focus single great-grandson Paolo: dims Belen, Carlos, Alicia, Xavier, and siblings!
        val stPaolo = GenerationBloodlineExplorerEngine.buildState(clan, "rizaldy", TraceDirection.DESCENDANTS, 4, "paolo")!!
        assertEquals(setOf("rizaldy", "arturo", "andres", "paolo"), stPaolo.activeNodeIds)
        assertFalse(stPaolo.nodesById["belen"]!!.isActive)
        assertFalse(stPaolo.nodesById["danica"]!!.isActive)
        assertEquals("Rizaldy is Paolo's Great-Grandfather · Paolo is Rizaldy's Great-Grandson", stPaolo.focusedSummary?.twoWayRole)
        assertZeroLayoutOverlaps(stPaolo)
    }

    @Test
    fun `middle generation member andres supports both descendants and ascendants directions`() {
        val clan = buildOjeda24PersonClan()
        val stDown = GenerationBloodlineExplorerEngine.buildState(clan, "andres", TraceDirection.DESCENDANTS, 2, null)!!
        assertTrue(stDown.availability.hasBothDirections)
        assertEquals(setOf("andres", "camille", "paolo", "danica", "enzo"), stDown.visibleIds)

        val stUp3 = GenerationBloodlineExplorerEngine.buildState(clan, "andres", TraceDirection.ASCENDANTS, 3, null)!!
        assertEquals(
            setOf("andres", "alicia", "arturo", "marisol", "rizaldy", "elena", "belen", "carlos", "xavier"),
            stUp3.visibleIds
        )
        assertFalse(stUp3.visibleIds.contains("camille"))
        assertFalse(stUp3.visibleIds.contains("marco"))
        assertFalse(stUp3.visibleIds.contains("lorna"))
        assertZeroLayoutOverlaps(stUp3)
    }

    @Test
    fun `adoptive children stay quarantined from biological bloodline and half siblings label cleanly`() {
        val family = listOf(
            Person(id = "dad", firstName = "Jose", lastName = "Reyes", gender = "Male"),
            Person(id = "mom1", firstName = "Maria", lastName = "Cruz", gender = "Female"),
            Person(id = "mom2", firstName = "Ana", lastName = "Diaz", gender = "Female"),
            Person(id = "bio1", firstName = "Luis", lastName = "Reyes", gender = "Male", fatherId = "dad", motherId = "mom1"),
            Person(id = "half1", firstName = "Carla", lastName = "Reyes", gender = "Female", fatherId = "dad", motherId = "mom2"),
            Person(
                id = "adopted1", firstName = "Miko", lastName = "Reyes", gender = "Male",
                fatherId = "dad", motherId = "mom1",
                fatherRelationshipType = "Adoptive", motherRelationshipType = "Adoptive"
            )
        )

        val st = GenerationBloodlineExplorerEngine.buildState(family, "bio1", TraceDirection.ASCENDANTS, 2, "half1")!!
        assertFalse("Adoptive child has 0% biological blood so excluded from bio bloodline map", st.visibleIds.contains("adopted1"))
        assertTrue("Half-sister Carla shares biological father so included", st.visibleIds.contains("half1"))
        assertEquals("Half Sister", st.focusedSummary?.shortRoleOfTarget)
        assertEquals("25%", st.focusedSummary?.percentageLabel)
    }

    @Test
    fun `single person tree and five generation tree handle gracefully without crash`() {
        val solo = listOf(Person(id = "solo", firstName = "Elena", lastName = "Santos", gender = "Female"))
        val stSolo = GenerationBloodlineExplorerEngine.buildState(solo, "solo")!!
        assertEquals(setOf("solo"), stSolo.visibleIds)
        assertTrue(stSolo.availableGenOptions.isEmpty())
        assertTrue(stSolo.animatedEdges.isEmpty())

        val deep5 = listOf(
            Person(id = "g1", firstName = "One", lastName = "Clan", gender = "Male"),
            Person(id = "g2", firstName = "Two", lastName = "Clan", gender = "Male", fatherId = "g1"),
            Person(id = "g3", firstName = "Three", lastName = "Clan", gender = "Male", fatherId = "g2"),
            Person(id = "g4", firstName = "Four", lastName = "Clan", gender = "Male", fatherId = "g3"),
            Person(id = "g5", firstName = "Five", lastName = "Clan", gender = "Male", fatherId = "g4")
        )
        val st5 = GenerationBloodlineExplorerEngine.buildState(deep5, "g1", TraceDirection.DESCENDANTS, 5, "g5")!!
        assertEquals(listOf(2, 3, 4, 5), st5.availableGenOptions.map { it.depth })
        assertEquals("6.25%", st5.focusedSummary?.percentageLabel)
        assertEquals("4th Degree", st5.focusedSummary?.degreeLabel)
        assertEquals("5th Gen", st5.availableGenOptions.last().title)
    }

    @Test
    fun `smart member picker groups by parent household and supports search and gen filter`() {
        val clan = buildOjeda24PersonClan()
        val gen4Groups = GenerationBloodlineExplorerEngine.buildMemberPickerGroups(clan, "", selectedGenFilter = 4)
        assertEquals(3, gen4Groups.size) // Andres & Camille, Marco & Alicia, Xavier & Grace
        assertEquals(9, gen4Groups.sumOf { it.members.size })

        // Search by middle name ("Lim") or parent name ("Xavier")
        val byMiddle = GenerationBloodlineExplorerEngine.buildMemberPickerGroups(clan, "Lim", null)
        assertTrue(byMiddle.flatMap { it.members }.any { it.id == "paolo" })

        val byParent = GenerationBloodlineExplorerEngine.buildMemberPickerGroups(clan, "Xavier", null)
        assertTrue(byParent.flatMap { it.members }.any { it.id == "tomas" })
    }

    @Test
    fun `ordinal helper avoids 1th 2th 3th typos cleanly`() {
        assertEquals("1st", RelationshipExplainer.formatOrdinal(1))
        assertEquals("2nd", RelationshipExplainer.formatOrdinal(2))
        assertEquals("3rd", RelationshipExplainer.formatOrdinal(3))
        assertEquals("4th", RelationshipExplainer.formatOrdinal(4))
        assertEquals("11th", RelationshipExplainer.formatOrdinal(11))
        assertEquals("12th", RelationshipExplainer.formatOrdinal(12))
        assertEquals("13th", RelationshipExplainer.formatOrdinal(13))
        assertEquals("21st", RelationshipExplainer.formatOrdinal(21))
    }

    @Test
    fun `remarried father half-sibling downward stem does not falsely originate from current wife heart`() {
        val family = listOf(
            Person(id = "dad", firstName = "Roberto", lastName = "Cruz", gender = "Male", spouseId = "wife2", formerSpouseIds = listOf("wife1")),
            Person(id = "wife1", firstName = "Maria", lastName = "Santos", gender = "Female", formerSpouseIds = listOf("dad")),
            Person(id = "wife2", firstName = "Elena", lastName = "Reyes", gender = "Female", spouseId = "dad"),
            Person(id = "child1", firstName = "Marco", lastName = "Cruz", gender = "Male", fatherId = "dad", motherId = "wife1"),
            Person(id = "child2", firstName = "Sofia", lastName = "Cruz", gender = "Female", fatherId = "dad", motherId = "wife2")
        )
        val st = GenerationBloodlineExplorerEngine.buildState(family, "dad", TraceDirection.DESCENDANTS, 2, null)!!
        val edgeToChild1 = st.animatedEdges.first { it.vId == "child1" }
        val edgeToChild2 = st.animatedEdges.first { it.vId == "child2" }
        assertFalse("Child from former spouse must NOT drop out of current wife's heart", edgeToChild1.useCoupleCenter)
        assertTrue("Child of dad + current wife SHOULD drop out of their shared heart", edgeToChild2.useCoupleCenter)
    }

    @Test
    fun `generation tile subtitles stay descriptive and suffix names never produce double periods`() {
        val clan = buildOjeda24PersonClan()
        val stDown = GenerationBloodlineExplorerEngine.buildState(clan, "rizaldy", TraceDirection.DESCENDANTS, 4, "paolo")!!
        assertEquals("3 Children", stDown.availableGenOptions[0].subtitle)
        assertEquals("6 Descendants", stDown.availableGenOptions[1].subtitle)
        assertEquals("15 Descendants", stDown.availableGenOptions[2].subtitle)
        assertFalse("Suffix Sr. must not create double period Sr..", stDown.focusedSummary!!.plainStory.contains(".."))

        val stUp = GenerationBloodlineExplorerEngine.buildState(clan, "paolo", TraceDirection.ASCENDANTS, 3, null)!!
        assertEquals("4 Blood Relatives", stUp.availableGenOptions[0].subtitle)
        assertEquals("9 Blood Relatives", stUp.availableGenOptions[1].subtitle)
    }

    @Test
    fun `nozel unlocks 2nd 3rd and 4th gen collateral nephews and grandnephew with double red lines and clean co-parent ordering`() {
        val santos = listOf(
            Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952", spouseId = "maria"),
            Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1955", spouseId = "juan"),
            Person(id = "grace", firstName = "Grace", lastName = "Santos", gender = "Female", birthDate = "2001", spouseId = "carlo"),
            Person(id = "nozel", firstName = "Nozel", lastName = "Santos", gender = "Male", birthDate = "2024", fatherId = "juan", motherId = "grace", isVerifiedConsanguineousBirth = false),
            Person(id = "roberto", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1975", fatherId = "juan", motherId = "maria"),
            Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1977", fatherId = "juan", motherId = "maria"),
            Person(id = "tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1979", fatherId = "juan", motherId = "maria", spouseId = "lorna"),
            Person(id = "lorna", firstName = "Lorna", lastName = "Santos", gender = "Female", birthDate = "1980", spouseId = "tomas"),
            Person(id = "carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1981", fatherId = "juan", motherId = "maria", spouseId = "leon"),
            Person(id = "leon", firstName = "Leon", lastName = "Cremen", gender = "Male", birthDate = "1980", spouseId = "carmella"),
            Person(id = "luna", firstName = "Luna", lastName = "Santos", gender = "Female", birthDate = "1983", fatherId = "juan", motherId = "maria"),
            Person(id = "carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2000", fatherId = "tomas", motherId = "lorna", spouseId = "grace"),
            Person(id = "renzo", firstName = "Renzo", lastName = "Santos", gender = "Male", birthDate = "2002", fatherId = "tomas", motherId = "lorna"),
            Person(id = "paolo", firstName = "Paolo", lastName = "Santos", gender = "Male", birthDate = "2003", fatherId = "tomas", motherId = "lorna"),
            Person(id = "darius", firstName = "Darius", lastName = "Santos", gender = "Male", birthDate = "2004", fatherId = "tomas", motherId = "luna", isVerifiedConsanguineousBirth = true),
            Person(id = "louiss", firstName = "Louiss", lastName = "Cremen", gender = "Male", birthDate = "2005", fatherId = "leon", motherId = "carmella"),
            Person(id = "nino", firstName = "Nino", lastName = "Santos", gender = "Male", birthDate = "2023", fatherId = "renzo")
        )

        // 2nd Gen: Parents (Juan, Grace) + 5 Half-Siblings = 7 blood relatives, with 3rd & 4th Gen tabs available!
        val st2 = GenerationBloodlineExplorerEngine.buildState(santos, "nozel", TraceDirection.ASCENDANTS, 2, null)!!
        assertEquals(listOf(2, 3, 4), st2.availableGenOptions.map { it.depth })
        assertEquals(7, st2.allBloodIds.size)
        assertNotNull("2nd Gen must guide user toward 3rd Gen sibling branches", st2.secondGenHint)

        // 3rd Gen: Unlocks all 5 Half-Nephews (Carlo, Renzo, Paolo, Darius, Louiss) = 12 blood relatives!
        val st3 = GenerationBloodlineExplorerEngine.buildState(santos, "nozel", TraceDirection.ASCENDANTS, 3, null)!!
        assertEquals(12, st3.allBloodIds.size)
        for (nephew in listOf("carlo", "renzo", "paolo", "darius", "louiss")) {
            assertTrue("Half-nephew $nephew must unlock on 3rd Gen", st3.visibleIds.contains(nephew))
        }

        // 4th Gen: Unlocks Half-Grandnephew Nino = 13 blood relatives, ZERO 0%-blood non-parent in-laws!
        val st4 = GenerationBloodlineExplorerEngine.buildState(santos, "nozel", TraceDirection.ASCENDANTS, 4, null)!!
        assertEquals(13, st4.allBloodIds.size)
        assertTrue("Half-grandnephew Nino must unlock on 4th Gen", st4.visibleIds.contains("nino"))
        for (nonParentInLaw in listOf("maria", "lorna", "leon")) {
            assertFalse("0%-blood non-parent in-law $nonParentInLaw must never appear on Nozel's bloodline map", st4.visibleIds.contains(nonParentInLaw))
        }

        // Option B: Nozel (0%-blood Juan + Grace) uses SINGLE solid red line (UNMARRIED · PROHIBITED, isPedigreeCollapse = false);
        // Darius (blood siblings Tomas + Luna) uses DOUBLE solid red lines (PEDIGREE COLLAPSE, isPedigreeCollapse = true)!
        val nozelUnion = st4.consanguineousUnions.firstOrNull { it.childId == "nozel" }
        assertNotNull("Juan + Grace -> Nozel MUST emit single-red-line Art. 38(3) union", nozelUnion)
        assertFalse("0%-blood Juan + Grace -> Nozel must NOT use double Pedigree Collapse rails", nozelUnion!!.isPedigreeCollapse)
        assertEquals("NON-MARITAL · ART. 38", nozelUnion.badgeLabel)
        val dariusUnion = st4.consanguineousUnions.firstOrNull { it.childId == "darius" }
        assertNotNull("Blood siblings Tomas + Luna -> Darius MUST emit official double red line consanguineousUnion", dariusUnion)
        assertTrue(dariusUnion!!.isPedigreeCollapse)
        assertEquals("PEDIGREE COLLAPSE", dariusUnion.badgeLabel)

        // Zero-Crossing Co-Parent Adjacency: Grace sits strictly LEFT of Juan, and Tomas & Luna sit adjacent (Carmella NOT trapped between!)
        assertTrue(
            "Grace (${st4.nodesById["grace"]!!.x}) must sit strictly LEFT of Juan (${st4.nodesById["juan"]!!.x})",
            st4.nodesById["grace"]!!.x < st4.nodesById["juan"]!!.x
        )
        val tomasX = st4.nodesById["tomas"]!!.x
        val lunaX = st4.nodesById["luna"]!!.x
        val carmellaX = st4.nodesById["carmella"]!!.x
        assertFalse(
            "Carmella ($carmellaX) must NEVER be trapped between co-parents Tomas ($tomasX) and Luna ($lunaX)",
            carmellaX > minOf(tomasX, lunaX) && carmellaX < maxOf(tomasX, lunaX)
        )
        assertZeroLayoutOverlaps(st4)
    }
}
