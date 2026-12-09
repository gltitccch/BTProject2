package com.example.btproject2

import com.example.btproject2.engine.BloodlinePipeNetworkEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Exhaustive mathematical & wave-physics proof suite for [BloodlinePipeNetworkEngine] and
 * [GenerationBloodlineExplorerEngine]'s exit-port child ordering.
 *
 * Proves:
 *  1. Zero self-collision hairpin loops on solo parents (Arthur -> Richard, Richard -> Karl, etc.).
 *  2. Exit-port child ordering puts left-parent solo kids strictly LEFT of shared ♥ couple kids
 *     (eliminating half-sibling X-crossings structurally before a single line is drawn).
 *  3. Zero fused horizontal bars when multiple overlapping tracks share a generation gap.
 *  4. Physics-synced junction splitting emits strictly 1 orb down a shared couple trunk and
 *     ZERO colliding orbs across every sampled animation frame (t = 0.05..0.95).
 *  5. Upward ascendant traces ride the exact same busY as their resting FamilyPipeGroup.
 */
class BloodlinePipeNetworkEngineTest {

    private fun maloneHalfSiblingAndMultiChildFamily(): List<Person> = listOf(
        // Gen 1: Arthur ♥ Beatrice
        Person(id = "am", firstName = "Arthur", lastName = "Malone", gender = "Male", birthDate = "1935", spouseId = "bh"),
        Person(id = "bh", firstName = "Beatrice", lastName = "Hayes", gender = "Female", birthDate = "1938", spouseId = "am"),
        // Gen 2: Richard is Arthur's SOLO son (born LATER than Thomas to stress-test exit-port sorting!)
        //        Thomas, Clara, David are Arthur ♥ Beatrice's shared children.
        Person(id = "tm", firstName = "Thomas", lastName = "Malone", gender = "Male", birthDate = "1958", fatherId = "am", motherId = "bh"),
        Person(id = "cm", firstName = "Clara", lastName = "Malone", gender = "Female", birthDate = "1960", fatherId = "am", motherId = "bh"),
        Person(id = "dm", firstName = "David", lastName = "Malone", gender = "Male", birthDate = "1962", fatherId = "am", motherId = "bh"),
        Person(id = "rm", firstName = "Richard", lastName = "Malone", gender = "Male", birthDate = "1964", fatherId = "am"),
        // Gen 3: solo-parent children under Richard & Thomas (used to trigger self-collision jogs!)
        Person(id = "km", firstName = "Karl", lastName = "Malone", gender = "Male", birthDate = "1990", fatherId = "rm"),
        Person(id = "em", firstName = "Elena", lastName = "Malone", gender = "Female", birthDate = "1992", fatherId = "rm"),
        Person(id = "lm", firstName = "Lucas", lastName = "Malone", gender = "Male", birthDate = "1989", fatherId = "tm"),
        Person(id = "sm", firstName = "Sofia", lastName = "Malone", gender = "Female", birthDate = "1991", fatherId = "tm")
    )

    @Test
    fun maloneHalfSiblingTree_zeroHairpinLoops_zeroCrossings_zeroOrbCollisions() {
        val family = maloneHalfSiblingAndMultiChildFamily()
        val state = requireNotNull(
            GenerationBloodlineExplorerEngine.buildState(
                persons = family,
                anchorId = "am",
                requestedDirection = GenerationBloodlineExplorerEngine.TraceDirection.DESCENDANTS,
                requestedGenDepth = 3
            )
        )

        // 1. Exit-Port Layout Ordering: Arthur's solo son Richard (even though born later in 1964!)
        //    must sit strictly to the LEFT of Arthur ♥ Beatrice's shared children (Thomas, Clara, David).
        val rmX = state.nodesById["rm"]!!.x
        val tmX = state.nodesById["tm"]!!.x
        val cmX = state.nodesById["cm"]!!.x
        val dmX = state.nodesById["dm"]!!.x
        assertTrue("Left-parent solo child Richard ($rmX) must sit strictly LEFT of shared couple child Thomas ($tmX)", rmX < tmX)
        assertTrue("Shared children must remain ordered left-to-right", tmX < cmX && cmX < dmX)

        val network = BloodlinePipeNetworkEngine.buildNetwork(state)

        // 2. ZERO self-collision hairpin detours: all adjacent-gen solo & couple links live cleanly in familyGroups
        assertTrue("Adjacent-generation tree must have ZERO crossGen detour pipes", network.crossGenPipes.isEmpty())
        assertTrue("Must have familyGroups for Arthur solo, Arthur♥Beatrice, Richard, and Thomas", network.familyGroups.size == 4)

        // 3. ZERO overlapping horizontal bars within any generation gap
        network.familyGroups.groupBy { "${it.parentGen}->${it.childGen}" }.forEach { (gap, groups) ->
            for (i in groups.indices) {
                for (j in i + 1 until groups.size) {
                    val a = groups[i]
                    val b = groups[j]
                    val xOverlap = !(a.spineMaxX + 8f < b.spineMinX || a.spineMinX - 8f > b.spineMaxX)
                    if (xOverlap) {
                        assertTrue(
                            "Overlapping horizontal tracks in gap $gap must occupy separated lanes (yA=${a.busY}, yB=${b.busY})",
                            abs(a.busY - b.busY) >= 10f
                        )
                    }
                }
            }
        }

        // 4. Shared couple trunk builds ONE single DownwardWaveGroup for all 3 shared children (Thomas, Clara, David)
        val coupleWave = network.downwardWaveGroups.firstOrNull { it.childDrops.size == 3 }
        assertTrue("Arthur ♥ Beatrice's 3 shared children must share ONE junction-split wave group", coupleWave != null)

        // 5. Physics-synced junction splitting: strictly 1 orb on shared trunk, ZERO colliding orbs at every frame!
        val trunkT = (coupleWave!!.trunkLen * 0.5f) / coupleWave.maxTotalDistance
        val trunkFrame = BloodlinePipeNetworkEngine.sampleDownwardJunctionWave(coupleWave, trunkT, emitOrbs = true)
        assertEquals("Shared trunk must emit strictly ONE single orb (never 3 colliding orbs!)", 1, trunkFrame.orbs.size)
        assertEquals("Shared trunk must emit strictly ONE vertical segment (zero 3x muddy overdraw!)", 1, trunkFrame.segments.size)

        // Sweep across 19 frames for Stage 0 across ALL active Stage-0 wave groups -> verify ZERO orb collisions!
        val stage0Groups = network.downwardWaveGroups.filter { it.stepIndex == 0 }
        for (step in 1..19) {
            val t = step / 20f
            val allOrbs = stage0Groups.flatMap { g ->
                BloodlinePipeNetworkEngine.sampleDownwardJunctionWave(g, t, emitOrbs = true).orbs
            }
            for (i in allOrbs.indices) {
                for (j in i + 1 until allOrbs.size) {
                    val dist = hypot((allOrbs[i].x - allOrbs[j].x).toDouble(), (allOrbs[i].y - allOrbs[j].y).toDouble())
                    assertTrue(
                        "Stage 0 orbs collided at t=$t: orbA=(${allOrbs[i].x},${allOrbs[i].y}) vs orbB=(${allOrbs[j].x},${allOrbs[j].y}), dist=$dist",
                        dist >= 12.0
                    )
                }
            }
        }
    }

    @Test
    fun assignHorizontalLanes_separatesOverlappingSpansAndSharesNonOverlappingSpans() {
        val overlapping = listOf(
            BloodlinePipeNetworkEngine.HorizontalChannelRequest("g1", "1->2", 100f, 340f, 150f, 110f, 190f, laneSpacing = 16f),
            BloodlinePipeNetworkEngine.HorizontalChannelRequest("g2", "1->2", 180f, 440f, 150f, 110f, 190f, laneSpacing = 16f),
            BloodlinePipeNetworkEngine.HorizontalChannelRequest("g3", "1->2", 220f, 500f, 150f, 110f, 190f, laneSpacing = 16f)
        )
        val ys = BloodlinePipeNetworkEngine.assignHorizontalLanes(overlapping)
        assertTrue(abs(ys["g1"]!! - ys["g2"]!!) >= 14f)
        assertTrue(abs(ys["g2"]!! - ys["g3"]!!) >= 14f)
        assertTrue(abs(ys["g1"]!! - ys["g3"]!!) >= 14f)

        val disjoint = listOf(
            BloodlinePipeNetworkEngine.HorizontalChannelRequest("left", "1->2", 50f, 180f, 150f, 110f, 190f, laneSpacing = 16f),
            BloodlinePipeNetworkEngine.HorizontalChannelRequest("right", "1->2", 260f, 420f, 150f, 110f, 190f, laneSpacing = 16f)
        )
        val disjointYs = BloodlinePipeNetworkEngine.assignHorizontalLanes(disjoint)
        assertEquals("Non-overlapping tracks share clean center height", disjointYs["left"]!!, disjointYs["right"]!!, 0.1f)
    }

    @Test
    fun upwardAscendantTrace_ridesExactSameBusYAsRestingFamilyPipeGroup() {
        val family = maloneHalfSiblingAndMultiChildFamily()
        val state = requireNotNull(
            GenerationBloodlineExplorerEngine.buildState(
                persons = family,
                anchorId = "lm", // Lucas -> Thomas -> Arthur ♥ Beatrice
                requestedDirection = GenerationBloodlineExplorerEngine.TraceDirection.ASCENDANTS,
                requestedGenDepth = 3
            )
        )
        val network = BloodlinePipeNetworkEngine.buildNetwork(state)
        assertTrue("Upward trace must build polyline wave edges", network.polylineWaveEdges.isNotEmpty())
        val upFromThomas = network.polylineWaveEdges.firstOrNull { !it.edge.isDownward && it.edge.uId == "tm" }
        val arthurBeatriceGroup = network.familyGroups.firstOrNull { it.isCoupleHeart && it.childDrops.any { d -> d.childId == "tm" } }
        assertTrue(upFromThomas != null && arthurBeatriceGroup != null)
        assertTrue(
            "Upward wave must ride the exact same busY as the resting pipe group",
            upFromThomas!!.points.any { abs(it.y - arthurBeatriceGroup!!.busY) < 0.5f }
        )
    }

    @Test
    fun nozelAndSantosClan_horizontalAdjacentRedRails_zeroBarCollisions_andTrunkAboveBarLaneOrdering() {
        val santos = listOf(
            Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952", spouseId = "maria"),
            Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1955", spouseId = "juan"),
            Person(id = "grace", firstName = "Grace", lastName = "Santos", gender = "Female", birthDate = "2001", spouseId = "carlo"),
            Person(id = "nozel", firstName = "Nozel", lastName = "Santos", gender = "Male", birthDate = "2024", fatherId = "juan", motherId = "grace"),
            Person(id = "roberto", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1975", fatherId = "juan", motherId = "maria"),
            Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1977", fatherId = "juan", motherId = "maria"),
            Person(id = "tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1979", fatherId = "juan", motherId = "maria"),
            Person(id = "carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1981", fatherId = "juan", motherId = "maria"),
            Person(id = "luna", firstName = "Luna", lastName = "Santos", gender = "Female", birthDate = "1983", fatherId = "juan", motherId = "maria"),
            Person(id = "carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2000", fatherId = "tomas", spouseId = "grace"),
            Person(id = "renzo", firstName = "Renzo", lastName = "Santos", gender = "Male", birthDate = "2002", fatherId = "tomas"),
            Person(id = "paolo", firstName = "Paolo", lastName = "Santos", gender = "Male", birthDate = "2003", fatherId = "tomas"),
            Person(id = "darius", firstName = "Darius", lastName = "Santos", gender = "Male", birthDate = "2004", fatherId = "tomas", motherId = "luna", isVerifiedConsanguineousBirth = true),
            Person(id = "louiss", firstName = "Louiss", lastName = "Cremen", gender = "Male", birthDate = "2005", motherId = "carmella"),
            Person(id = "nino", firstName = "Nino", lastName = "Santos", gender = "Male", birthDate = "2023", fatherId = "renzo")
        )

        val stNozel = requireNotNull(
            GenerationBloodlineExplorerEngine.buildState(
                persons = santos,
                anchorId = "nozel",
                requestedDirection = GenerationBloodlineExplorerEngine.TraceDirection.ASCENDANTS,
                requestedGenDepth = 4
            )
        )
        val netNozel = BloodlinePipeNetworkEngine.buildNetwork(stNozel)
        val nozelCu = netNozel.consangUnions.firstOrNull { it.union.childId == "nozel" }
        val dariusCu = netNozel.consangUnions.firstOrNull { it.union.childId == "darius" }
        assertTrue("0%-blood Grace + Juan -> Nozel renders horizontal-adjacent SINGLE red bar (isPedigreeCollapse = false)", nozelCu != null && nozelCu.isHorizontalAdjacent && !nozelCu.union.isPedigreeCollapse)
        assertTrue("Blood siblings Tomas ══ Luna must render as crisp horizontal-adjacent double red bar", dariusCu != null && dariusCu.isHorizontalAdjacent && dariusCu.union.isPedigreeCollapse)

        // Verify trunk-above-bar lane priority: track whose srcX falls inside another overlapping track's span
        // receives a strictly higher (smaller Y) lane so its vertical trunk NEVER crosses the other bar!
        val renzoTrack = BloodlinePipeNetworkEngine.HorizontalChannelRequest(
            id = "renzo", gapKey = "3->4", minX = 40f, maxX = 300f,
            preferredY = 300f, minAllowedY = 250f, maxAllowedY = 350f, laneSpacing = 16f, srcX = 300f
        )
        val paoloTrack = BloodlinePipeNetworkEngine.HorizontalChannelRequest(
            id = "paolo", gapKey = "3->4", minX = 180f, maxX = 450f,
            preferredY = 300f, minAllowedY = 250f, maxAllowedY = 350f, laneSpacing = 16f, srcX = 450f
        )
        val lanes = BloodlinePipeNetworkEngine.assignHorizontalLanes(listOf(renzoTrack, paoloTrack))
        assertTrue(
            "Renzo (srcX=300 inside Paolo's [180..450]) MUST get an UPPER lane (${lanes["renzo"]}) above Paolo (${lanes["paolo"]})",
            lanes["renzo"]!! < lanes["paolo"]!!
        )
    }
}
