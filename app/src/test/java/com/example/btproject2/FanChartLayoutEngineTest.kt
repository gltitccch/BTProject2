package com.example.btproject2

import com.example.btproject2.engine.FanChartLayoutEngine
import com.example.btproject2.engine.FanChartLayoutEngine.FanMode
import com.example.btproject2.models.BugarinClanData
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FanChartLayoutEngineTest {

    private fun buildSyntheticClan200(): List<Person> {
        val list = mutableListOf<Person>()
        var seq = 1
        fun nextId() = "p_${seq++}"

        val founder = Person(
            id = nextId(),
            firstName = "Lorenzo",
            lastName = "Santos",
            gender = "Male",
            birthDate = "1898-04-12",
            isLiving = false,
            deathDate = "1974-10-02",
            spouseId = "p_sp1"
        )
        val founderSpouse = Person(
            id = "p_sp1",
            firstName = "Remedios",
            lastName = "Santos",
            gender = "Female",
            birthDate = "1902-07-19",
            isLiving = false,
            deathDate = "1981-03-11",
            spouseId = founder.id
        )
        list.add(founder)
        list.add(founderSpouse)

        // Gen 2: 5 branches with intentionally uneven child counts
        val weights = listOf(6, 1, 5, 2, 4)
        val surnames = listOf("Santos", "Reyes", "Cruz", "Mendoza", "Bautista")
        val gen2 = weights.mapIndexed { bi, _ ->
            val p = Person(
                id = nextId(),
                firstName = "Child2_$bi",
                lastName = surnames[bi],
                gender = if (bi % 2 == 0) "Male" else "Female",
                fatherId = founder.id,
                motherId = founderSpouse.id,
                birthDate = "${1924 + bi * 2}-01-15",
                isLiving = bi >= 3
            )
            list.add(p)
            p
        }

        // Gen 3
        val gen3 = mutableListOf<Person>()
        gen2.forEachIndexed { bi, p2 ->
            repeat(weights[bi]) { k ->
                val p3 = Person(
                    id = nextId(),
                    firstName = "Gen3_${bi}_$k",
                    lastName = p2.lastName,
                    gender = if (k % 2 == 0) "Female" else "Male",
                    fatherId = if (p2.gender == "Male") p2.id else null,
                    motherId = if (p2.gender == "Female") p2.id else null,
                    fatherRelationshipType = if (bi == 2 && k == 1) "Adoptive" else "Biological",
                    birthDate = "${1950 + bi + k}-05-10",
                    isLiving = true
                )
                list.add(p3)
                gen3.add(p3)
            }
        }

        // Gen 4
        val gen4 = mutableListOf<Person>()
        var idx = 0
        while (list.size < 110) {
            val p3 = gen3[idx % gen3.size]
            val p4 = Person(
                id = nextId(),
                firstName = "Gen4_$idx",
                lastName = p3.lastName,
                gender = if (idx % 2 == 0) "Male" else "Female",
                fatherId = if (p3.gender == "Male") p3.id else null,
                motherId = if (p3.gender == "Female") p3.id else null,
                birthDate = "${1976 + (idx % 18)}-08-22",
                isLiving = idx % 11 != 0
            )
            list.add(p4)
            gen4.add(p4)
            idx++
        }

        // Gen 5 up to 200 members
        var idx4 = 0
        while (list.size < 200) {
            val p4 = gen4[idx4 % gen4.size]
            val p5 = Person(
                id = nextId(),
                firstName = "Gen5_$idx4",
                lastName = p4.lastName,
                gender = if (idx4 % 2 == 0) "Female" else "Male",
                fatherId = if (p4.gender == "Male") p4.id else null,
                motherId = if (p4.gender == "Female") p4.id else null,
                birthDate = "${2002 + (idx4 % 20)}-03-14",
                isLiving = true
            )
            list.add(p5)
            idx4++
        }

        return list
    }

    @Test
    fun allClanLayout_placesAll200MembersWithZeroOverlaps() {
        val persons = buildSyntheticClan200()
        val result = FanChartLayoutEngine.computeLayout(
            persons = persons,
            mode = FanMode.ALL_CLAN,
            sweepDegrees = 360f
        )

        val placedIds = (result.center.centerMemberIds + result.slices.mapNotNull { it.person?.id }).toSet()
        assertEquals(200, placedIds.size)
        persons.forEach { p ->
            assertTrue("Missing member ${p.id} in 200-member fan layout", placedIds.contains(p.id))
        }

        assertTrue(result.isGrownPlant)
        assertTrue(result.ringCount >= 4)

        // Verify valid radii & no angular overlap within any ring
        result.slices.groupBy { it.ringIndex }.forEach { (ringIdx, ringSlices) ->
            val sorted = ringSlices.sortedBy { it.startAngleDeg }
            for (i in sorted.indices) {
                val cur = sorted[i]
                assertTrue("Ring $ringIdx invalid radius", cur.outerRadius > cur.innerRadius)
                assertTrue("Slice sweep must be <= 359.6f", cur.sweepDeg <= 359.61f)
                if (i + 1 < sorted.size) {
                    val nxt = sorted[i + 1]
                    assertTrue(
                        "Ring $ringIdx slices overlap: ${cur.endAngleDeg} > ${nxt.startAngleDeg}",
                        cur.endAngleDeg <= nxt.startAngleDeg + 0.05f
                    )
                }
            }
        }
    }

    @Test
    fun allClanLayout_largeDatasetStressTest_placesEveryMemberCleanly() {
        val clan = BugarinClanData.createMembers()
        val result = FanChartLayoutEngine.computeLayout(
            persons = clan,
            mode = FanMode.ALL_CLAN,
            sweepDegrees = 250f
        )
        val placedIds = (result.center.centerMemberIds + result.slices.mapNotNull { it.person?.id }).toSet()
        assertEquals(clan.size, placedIds.size)
        clan.forEach { p ->
            assertTrue("Dataset member ${p.id} missing from Fan Chart layout", placedIds.contains(p.id))
        }
    }

    @Test
    fun proportionalBranchAlignment_childrenStayInsideParentArcAndLargerBranchGetsMoreSpace() {
        val persons = buildSyntheticClan200()
        val result = FanChartLayoutEngine.computeLayout(
            persons = persons,
            mode = FanMode.ALL_CLAN,
            sweepDegrees = 250f
        )

        val sliceByPersonId = result.slices.filter { !it.isGhost && it.person != null }
            .associateBy { it.person!!.id }

        // Branch 0 has weight 6 children in Gen 3, Branch 1 has weight 1 child -> Branch 0 must be strictly wider!
        val bigBranchSlice = sliceByPersonId["p_2"]!!
        val smallBranchSlice = sliceByPersonId["p_3"]!!
        assertTrue(
            "Larger branch (${bigBranchSlice.sweepDeg}°) must span strictly more arc than tiny branch (${smallBranchSlice.sweepDeg}°)",
            bigBranchSlice.sweepDeg > smallBranchSlice.sweepDeg * 1.5f
        )

        // Every direct child of bigBranchSlice must sit strictly inside bigBranchSlice's angular boundaries
        val childrenOfBig = persons.filter { it.fatherId == bigBranchSlice.person!!.id || it.motherId == bigBranchSlice.person!!.id }
        assertTrue(childrenOfBig.isNotEmpty())
        childrenOfBig.forEach { ch ->
            val chSlice = sliceByPersonId[ch.id]!!
            assertTrue(
                "Child start ${chSlice.startAngleDeg} < parent start ${bigBranchSlice.startAngleDeg}",
                chSlice.startAngleDeg >= bigBranchSlice.startAngleDeg - 0.5f
            )
            assertTrue(
                "Child end ${chSlice.endAngleDeg} > parent end ${bigBranchSlice.endAngleDeg}",
                chSlice.endAngleDeg <= bigBranchSlice.endAngleDeg + 0.5f
            )
        }
    }

    @Test
    fun ancestorWheel_supportsSixGenerationsBeyondOldFourCap() {
        // Build linear 7-person vertical chain (Child + 6 ancestor tiers = 6 ancestor rings!)
        val chain = mutableListOf<Person>()
        var childId: String? = null
        // Build from Child -> P1 -> P2 -> P3 -> P4 -> P5 -> P6
        val p6 = Person(id = "a6", firstName = "Gen6", lastName = "Root", gender = "Male")
        val p5 = Person(id = "a5", firstName = "Gen5", lastName = "Root", gender = "Male", fatherId = p6.id)
        val p4 = Person(id = "a4", firstName = "Gen4", lastName = "Root", gender = "Male", fatherId = p5.id)
        val p3 = Person(id = "a3", firstName = "Gen3", lastName = "Root", gender = "Male", fatherId = p4.id)
        val p2 = Person(id = "a2", firstName = "Gen2", lastName = "Root", gender = "Male", fatherId = p3.id)
        val p1 = Person(id = "a1", firstName = "Gen1", lastName = "Root", gender = "Male", fatherId = p2.id)
        val p1Mom = Person(id = "m1", firstName = "Mom1", lastName = "Maternal", gender = "Female")
        val focal = Person(id = "focal", firstName = "Focal", lastName = "Root", gender = "Male", fatherId = p1.id, motherId = p1Mom.id)
        chain.addAll(listOf(p6, p5, p4, p3, p2, p1, p1Mom, focal))

        val result = FanChartLayoutEngine.computeLayout(
            persons = chain,
            mode = FanMode.ANCESTOR_WHEEL,
            focalPersonId = focal.id,
            sweepDegrees = 250f,
            maxAncestorGenerations = 6
        )

        assertEquals(6, result.ringCount)
        assertTrue(result.slices.any { !it.isGhost && it.person?.id == "a6" && it.ringIndex == 5 })
        // Paternal half (-215..-90) vs Maternal half (-90..+35)
        val fatherSlice = result.slices.first { it.person?.id == "a1" }
        val motherSlice = result.slices.first { it.person?.id == "m1" }
        assertTrue(fatherSlice.midAngleDeg < -90f)
        assertTrue(motherSlice.midAngleDeg > -90f)
        assertEquals("Father", fatherSlice.roleLabel)
        assertEquals("Mother", motherSlice.roleLabel)
    }

    @Test
    fun shapes180And250And360_coverExpectedArcSymmetrically() {
        val persons = listOf(
            Person(id = "f", firstName = "Juan", lastName = "Dela Cruz", gender = "Male"),
            Person(id = "c1", firstName = "Ana", lastName = "Dela Cruz", gender = "Female", fatherId = "f"),
            Person(id = "c2", firstName = "Ben", lastName = "Dela Cruz", gender = "Male", fatherId = "f")
        )
        listOf(180f, 250f, 360f).forEach { deg ->
            val res = FanChartLayoutEngine.computeLayout(persons, mode = FanMode.ALL_CLAN, sweepDegrees = deg)
            assertEquals(deg, res.sweepDegrees, 0.01f)
            val minA = res.slices.minOf { it.startAngleDeg }
            val maxA = res.slices.maxOf { it.endAngleDeg }
            assertEquals(-90f, (minA + maxA) * 0.5f, 1.5f)
            res.slices.forEach { s ->
                assertTrue("Single slice sweep must stay <= 359.6f", s.sweepDeg <= 359.61f)
            }
        }
    }

    @Test
    fun bloodlineSpotlight_searchAndYearsFormatting_workCleanlyWithoutEmojis() {
        val gf = Person(id = "gf", firstName = "Mateo", lastName = "Santos", birthDate = "1900-01-01", isLiving = false, deathDate = "1975-06-15")
        val f = Person(id = "f", firstName = "Carlos", lastName = "Santos", fatherId = "gf", spouseId = "sp", birthDate = "1930-03-04")
        val sp = Person(id = "sp", firstName = "Lucia", lastName = "Santos", spouseId = "f", birthDate = "1933-09-12")
        val u = Person(id = "u", firstName = "Diego", lastName = "Santos", fatherId = "gf")
        val cousin = Person(id = "co", firstName = "Cousin", lastName = "Santos", fatherId = "u")
        val ch = Person(id = "ch", firstName = "Elena", lastName = "Santos", fatherId = "f", motherId = "sp")
        val list = listOf(gf, f, sp, u, cousin, ch)

        val spotlight = FanChartLayoutEngine.computeBloodlineSpotlight("f", list)
        assertTrue(spotlight.containsAll(listOf("gf", "f", "sp", "ch")))
        assertFalse(spotlight.contains("u"))
        assertFalse(spotlight.contains("co"))

        val searchByFirst = FanChartLayoutEngine.findSearchMatches("elena", list)
        assertEquals(listOf("ch"), searchByFirst.map { it.id })

        val searchByYear = FanChartLayoutEngine.findSearchMatches("1933", list)
        assertEquals(listOf("sp"), searchByYear.map { it.id })

        val years = FanChartLayoutEngine.formatYearsLabel(gf)
        assertEquals("(1900 – 1975)", years)
        assertFalse(years.contains("🕊"))
    }
}
