package com.example.btproject2

import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.models.BugarinClanData
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Mathematical geometry & zero-crossing proof suite for the upgraded Grid-Channel Planar Bus Solver,
 * union-group grid margins, solo adoptive union claiming, and Obstacle-Aware Cross-Gen Corridor Router.
 */
class TreeGridZeroOverlapRoutingTest {

    private data class RowBusGeometry(
        val unionKey: String,
        val lane: Int,
        val dropXs: List<Float>,
        val childXs: List<Float>,
        val barMinX: Float,
        val barMaxX: Float,
        val yBus: Float
    )

    private fun assertZeroNodeOverlaps(layout: TreeGridLayoutEngine.GridLayoutResult) {
        layout.nodes.groupBy { it.genRow }.forEach { (row, nodes) ->
            val sorted = nodes.sortedBy { it.colSlot }
            for (i in 1 until sorted.size) {
                val gap = sorted[i].colSlot - sorted[i - 1].colSlot
                assertTrue(
                    "Row $row node collision between ${sorted[i - 1].person.firstName} (${sorted[i - 1].colSlot}) " +
                        "and ${sorted[i].person.firstName} (${sorted[i].colSlot}), gap=$gap",
                    gap >= 0.95f
                )
            }
        }
    }

    /**
     * Converts every active non-consanguineous family bus on each generation row into exact 2D orthogonal
     * segments (parent stem, horizontal shelf bar, child drop stems) and mathematically proves ZERO crossings
     * and ZERO same-lane visual fusions.
     */
    private fun assertZeroFamilyBusCrossings(layout: TreeGridLayoutEngine.GridLayoutResult) {
        val consangChildren = layout.consanguineousUnions.map { it.childId.trim().lowercase() }.toSet()
        val eps = 0.02f

        val regularByRow = layout.unions
            .filter { !it.isFolded && it.childIds.isNotEmpty() }
            .groupBy { it.genRow }
        val unmarriedByRow = layout.unmarriedCoParentUnions
            .filter { !it.isFolded && it.childIds.isNotEmpty() }
            .groupBy { it.parentGenRow }
        val allRows = (regularByRow.keys + unmarriedByRow.keys).toSet()

        allRows.forEach { row ->
            val geoms = mutableListOf<RowBusGeometry>()
            regularByRow[row].orEmpty().forEach { u ->
                val visibleKidXs = u.childIds
                    .filter { it.trim().lowercase() !in consangChildren }
                    .mapNotNull { cid -> layout.nodeByPersonId[cid]?.colSlot }
                if (visibleKidXs.isEmpty()) return@forEach
                val minX = minOf(u.midColSlot, visibleKidXs.minOrNull()!!)
                val maxX = maxOf(u.midColSlot, visibleKidXs.maxOrNull()!!)
                geoms.add(
                    RowBusGeometry(
                        unionKey = u.unionKey,
                        lane = u.busLaneOffsetIndex,
                        dropXs = listOf(u.midColSlot),
                        childXs = visibleKidXs,
                        barMinX = minX,
                        barMaxX = maxX,
                        yBus = 100f + u.busLaneOffsetIndex * 15f
                    )
                )
            }
            unmarriedByRow[row].orEmpty().forEach { uu ->
                val visibleKidXs = uu.childIds.mapNotNull { cid -> layout.nodeByPersonId[cid]?.colSlot }
                if (visibleKidXs.isEmpty()) return@forEach
                val lCol = layout.nodeByPersonId[uu.leftParentId]?.colSlot ?: uu.midColSlot
                val rCol = layout.nodeByPersonId[uu.rightParentId]?.colSlot ?: uu.midColSlot
                val lStem = if (rCol > lCol + 0.3f) lCol + 0.16f else lCol
                val rStem = if (rCol > lCol + 0.3f) rCol - 0.16f else rCol
                val minX = minOf(lStem, rStem, visibleKidXs.minOrNull()!!)
                val maxX = maxOf(lStem, rStem, visibleKidXs.maxOrNull()!!)
                geoms.add(
                    RowBusGeometry(
                        unionKey = uu.unionKey,
                        lane = uu.busLaneOffsetIndex,
                        dropXs = listOf(lStem, rStem),
                        childXs = visibleKidXs,
                        barMinX = minX,
                        barMaxX = maxX,
                        yBus = 100f + uu.busLaneOffsetIndex * 15f
                    )
                )
            }

            for (i in geoms.indices) {
                val a = geoms[i]
                for (j in geoms.indices) {
                    if (i == j) continue
                    val b = geoms[j]

                    // 1. Same horizontal shelf must never overlap or touch without a clean visual gap
                    if (a.lane == b.lane && i < j) {
                        val separated = (a.barMaxX + 0.25f <= b.barMinX) || (b.barMaxX + 0.25f <= a.barMinX)
                        assertTrue(
                            "Row $row same-lane horizontal bar collision/fusion between ${a.unionKey} " +
                                "[${a.barMinX}..${a.barMaxX}] and ${b.unionKey} [${b.barMinX}..${b.barMaxX}] on lane ${a.lane}",
                            separated
                        )
                    }

                    // 2. Bus A's horizontal bar (at a.yBus) must NEVER cross ANY of Bus B's parent stems (0 .. b.yBus at dropX)
                    val barAIntersectsStemB = a.yBus <= b.yBus + 0.1f
                    for (dx in b.dropXs) {
                        val barASpansDropB = a.barMinX + eps < dx && dx < a.barMaxX - eps
                        assertFalse(
                            "Row $row crossing: ${a.unionKey} horizontal bar (lane ${a.lane}, [${a.barMinX}..${a.barMaxX}]) " +
                                "cuts across ${b.unionKey} parent stem at x=$dx (lane ${b.lane})",
                            barASpansDropB && barAIntersectsStemB
                        )
                    }

                    // 3. Bus A's horizontal bar (at a.yBus) must NEVER cross any of Bus B's child drops (b.yBus .. 200 at cx)
                    val barAIntersectsChildDropsB = a.yBus >= b.yBus - 0.1f
                    for (cx in b.childXs) {
                        val barASpansChildB = a.barMinX + eps < cx && cx < a.barMaxX - eps
                        assertFalse(
                            "Row $row crossing: ${a.unionKey} horizontal bar (lane ${a.lane}, [${a.barMinX}..${a.barMaxX}]) " +
                                "cuts across ${b.unionKey} child drop at x=$cx (lane ${b.lane})",
                            barASpansChildB && barAIntersectsChildDropsB
                        )
                    }
                }
            }
        }
    }

    @Test
    fun ojedaBlendedHousehold_zeroBusCrossingsAndCleanDaniellaJakeSeparation() {
        // Exact mirror of the live Ojeda Family topology that exposed the original overlapping lines bug
        val rizaldySr = Person(id = "ro_sr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Sr.", gender = "Male", spouseId = "jocelyn")
        val jocelyn = Person(id = "jocelyn", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", spouseId = "ro_sr")

        val felvin = Person(id = "felvin", firstName = "Felvin", lastName = "Sapitan", gender = "Male", birthDate = "1994-01-01", spouseId = "rica")
        val rica = Person(id = "rica", firstName = "Rica", lastName = "Ojeda", gender = "Female", birthDate = "1995-01-01", fatherId = "ro_sr", motherId = "jocelyn", spouseId = "felvin")
        val junnie = Person(id = "junnie", firstName = "Junnie", lastName = "Ojeda", gender = "Male", birthDate = "1997-01-01", fatherId = "ro_sr", motherId = "jocelyn")
        val rizaldyJr = Person(id = "ro_jr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Jr.", gender = "Male", birthDate = "1999-01-01", fatherId = "ro_sr", motherId = "jocelyn", spouseId = "daniella")
        val daniella = Person(id = "daniella", firstName = "Daniella", lastName = "Tuazon", gender = "Female", birthDate = "2000-01-01", spouseId = "ro_jr")
        val jake = Person(id = "jake", firstName = "Jake", lastName = "Ojeda", gender = "Male", birthDate = "2001-01-01", fatherId = "ro_sr", motherId = "jocelyn")

        // Gen 3 under Felvin ♥ Rica (blended: 4 shared + 2 solo)
        val frKids = (1..4).map { idx ->
            Person(id = "fr_shared_$idx", firstName = "Kid$idx", lastName = "Sapitan", gender = "Male", fatherId = "felvin", motherId = "rica")
        } + listOf(
            Person(id = "fr_solo_f", firstName = "SoloF", lastName = "Sapitan", gender = "Male", fatherId = "felvin"),
            Person(id = "fr_solo_r", firstName = "SoloR", lastName = "Ojeda", gender = "Female", motherId = "rica")
        )

        // Gen 3 under Rizaldy Jr. ♥ Daniella (exact blended structure from emulator!)
        val johnMichael = Person(id = "jp", firstName = "John Michael", lastName = "Ojeda", gender = "Male", fatherId = "ro_jr")
        val pichi = Person(id = "pichi", firstName = "Pichi", lastName = "Ojeda", gender = "Female", fatherId = "ro_jr", motherId = "daniella")
        val jobilee = Person(id = "jobilee", firstName = "Jobilee", lastName = "Ojeda", gender = "Female", fatherId = "ro_jr", motherId = "daniella")
        val ilegOro = Person(id = "ileg", firstName = "Ileg", lastName = "Oro", gender = "Male", fatherId = "ro_jr", motherId = "daniella")
        val bagi = Person(id = "bagi", firstName = "Bagi", lastName = "Tuazon", gender = "Male", motherId = "daniella")
        val emi = Person(id = "emi", firstName = "Emi", lastName = "Tuazon", gender = "Female", motherId = "daniella")

        // Gen 3 under Jake (Adoptive child)
        val kahit = Person(id = "kahit", firstName = "Kahit", lastName = "Ojeda", gender = "Male", adoptiveFatherId = "jake")

        // Gen 4 Pedigree Collapse child (Rizaldy Sr. Gen 1 + Pichi Gen 3)
        val selectOjeda = Person(
            id = "select",
            firstName = "Select",
            lastName = "Ojeda",
            gender = "Male",
            fatherId = "ro_sr",
            motherId = "pichi",
            isVerifiedConsanguineousBirth = true
        )

        val all = listOf(
            rizaldySr, jocelyn, felvin, rica, junnie, rizaldyJr, daniella, jake,
            johnMichael, pichi, jobilee, ilegOro, bagi, emi, kahit, selectOjeda
        ) + frKids

        val layout = TreeGridLayoutEngine.computeLayout(all)
        assertZeroNodeOverlaps(layout)
        assertZeroFamilyBusCrossings(layout)

        // Verify outer solo buses sit STRICTLY above (lower lane index) the inner couple heart bus
        val mainRizaldyDaniella = layout.unions.first {
            it.childIds.contains("pichi") && it.childIds.contains("jobilee")
        }
        val soloRizaldy = layout.unions.first { it.childIds.contains("jp") }
        val soloDaniella = layout.unions.first { it.childIds.contains("bagi") && it.childIds.contains("emi") }
        val soloJake = layout.unions.first { it.childIds.contains("kahit") }

        assertTrue(
            "Rizaldy Jr. solo bus (lane=${soloRizaldy.busLaneOffsetIndex}) must sit strictly ABOVE couple heart bus (lane=${mainRizaldyDaniella.busLaneOffsetIndex})",
            soloRizaldy.busLaneOffsetIndex < mainRizaldyDaniella.busLaneOffsetIndex
        )
        assertTrue(
            "Daniella solo bus (lane=${soloDaniella.busLaneOffsetIndex}) must sit strictly ABOVE couple heart bus (lane=${mainRizaldyDaniella.busLaneOffsetIndex})",
            soloDaniella.busLaneOffsetIndex < mainRizaldyDaniella.busLaneOffsetIndex
        )

        // Verify Daniella's rightmost child (Emi) and Jake's adoptive child (Kahit) have clean column breathing room
        val emiCol = layout.nodeByPersonId["emi"]!!.colSlot
        val kahitCol = layout.nodeByPersonId["kahit"]!!.colSlot
        assertTrue(
            "Kahit ($kahitCol) must sit cleanly to the right of Daniella's solo child Emi ($emiCol)",
            kahitCol - emiCol >= 1.2f
        )

        // Verify Jake aligns straight over his single adoptive child Kahit (clean vertical drop!)
        val jakeCol = layout.nodeByPersonId["jake"]!!.colSlot
        assertTrue(
            "Jake ($jakeCol) should align directly over Kahit ($kahitCol) for a clean drop",
            abs(jakeCol - kahitCol) < 0.05f
        )
        assertNotNull(soloJake)

        // Verify Select O. Ojeda is properly detected as an official NSGC Consanguineous / Pedigree Collapse union
        assertTrue(
            "Select O. Ojeda must be placed on the consanguineous pedigree collapse layer",
            layout.consanguineousUnions.any { it.childId == "select" && it.farParentId == "ro_sr" && it.closeParentId == "pichi" }
        )
    }

    @Test
    fun blendedRemarriageAndMultiSoloHouseholds_zeroBusCrossings() {
        val g1m = Person(id = "g1m", firstName = "Arthur", lastName = "Cruz", gender = "Male", spouseId = "g1f")
        val g1f = Person(id = "g1f", firstName = "Elena", lastName = "Reyes", gender = "Female", spouseId = "g1m")

        // Hub with former spouse (expanded) + current spouse + solo kids on both sides
        val hub = Person(
            id = "hub", firstName = "Mateo", lastName = "Cruz", gender = "Male",
            fatherId = "g1m", motherId = "g1f", spouseId = "curr", formerSpouseIds = listOf("ex")
        )
        val ex = Person(id = "ex", firstName = "Liza", lastName = "Tan", gender = "Female", formerSpouseIds = listOf("hub"))
        val curr = Person(id = "curr", firstName = "Sofia", lastName = "Lim", gender = "Female", spouseId = "hub")

        val exKid1 = Person(id = "ex_k1", firstName = "Noah", lastName = "Cruz", gender = "Male", fatherId = "hub", motherId = "ex")
        val hubSolo = Person(id = "hub_solo", firstName = "Liam", lastName = "Cruz", gender = "Male", fatherId = "hub")
        val shared1 = Person(id = "sh1", firstName = "Mia", lastName = "Cruz", gender = "Female", fatherId = "hub", motherId = "curr")
        val shared2 = Person(id = "sh2", firstName = "Lucas", lastName = "Cruz", gender = "Male", fatherId = "hub", motherId = "curr")
        val currSolo = Person(id = "curr_solo", firstName = "Chloe", lastName = "Lim", gender = "Female", motherId = "curr")

        // Neighboring brother with his own married + solo children right next door
        val bro = Person(id = "bro", firstName = "Marco", lastName = "Cruz", gender = "Male", fatherId = "g1m", motherId = "g1f", spouseId = "sil")
        val sil = Person(id = "sil", firstName = "Grace", lastName = "Go", gender = "Female", spouseId = "bro")
        val broSolo = Person(id = "bro_solo", firstName = "Owen", lastName = "Cruz", gender = "Male", fatherId = "bro")
        val broShared = Person(id = "bro_sh", firstName = "Zoe", lastName = "Cruz", gender = "Female", fatherId = "bro", motherId = "sil")

        val all = listOf(g1m, g1f, hub, ex, curr, exKid1, hubSolo, shared1, shared2, currSolo, bro, sil, broSolo, broShared)
        val layout = TreeGridLayoutEngine.computeLayout(
            persons = all,
            expandedFormerWingHubIds = setOf("hub")
        )

        assertZeroNodeOverlaps(layout)
        assertZeroFamilyBusCrossings(layout)
    }

    @Test
    fun soloAdoptiveChildUnderMarriedParent_usesSingleParentUnionNotCoupleHeart() {
        val marco = Person(id = "marco", firstName = "Marco", lastName = "Santos", gender = "Male", spouseId = "elena")
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Diaz", gender = "Female", spouseId = "marco")
        val sofia = Person(id = "sofia", firstName = "Sofia", lastName = "Santos", gender = "Female", fatherId = "marco", motherId = "elena")
        // Solo adoptive child linked ONLY to Marco (adoptiveFatherId set, biological fatherId/motherId null)
        val leo = Person(id = "leo", firstName = "Leo", lastName = "Santos", gender = "Male", adoptiveFatherId = "marco")

        val layout = TreeGridLayoutEngine.computeLayout(listOf(marco, elena, sofia, leo))
        assertZeroNodeOverlaps(layout)
        assertZeroFamilyBusCrossings(layout)

        val mainUnion = layout.unions.first { it.leftPersonId == "marco" && it.rightPersonId == "elena" }
        val marcoSoloUnion = layout.unions.firstOrNull {
            it.leftPersonId == "marco" && it.rightPersonId == "marco" && it.childIds.contains("leo")
        }

        assertNotNull("Solo adoptive child Leo must belong to Marco's single-parent union, NOT the couple heart", marcoSoloUnion)
        assertFalse("Couple heart union must NOT absorb Marco's solo adoptive child Leo", mainUnion.childIds.contains("leo"))
        assertTrue("Couple heart union must still own shared child Sofia", mainUnion.childIds.contains("sofia"))
        assertTrue(
            "Marco's solo adoptive bus must sit above Marco ♥ Elena's couple heart bus",
            marcoSoloUnion!!.busLaneOffsetIndex < mainUnion.busLaneOffsetIndex
        )
    }

    @Test
    fun obstacleAwareCorridor_ojedaPedigreeCollapse_neverCrossesHeartStemAndReportsBridgeOverpass() {
        // Coordinates modeled on InteractiveTreeActivity (1 dp = 1f logical check):
        // Gen 1: Rizaldy Sr. at x=460, Heart stem at x=526, Jocelyn at x=592; Gen 1->2 bus bar at y=162 from x=120..920
        // Gen 2 nodes: Felvin(120), Rica(252), Junnie(430), Rizaldy Jr.(600), Daniella(732), Jake(920)
        // Gen 3 Pichi at x=666; Gen 4 Select O. Ojeda at x=666, NSGC double bar at y=440
        val farX = 460f
        val farStartY = 118f
        val targetX = 666f
        val barY = 440f
        val heartStemX = 526f
        val gen1BusY = 162f

        val blockingNodeXs = listOf(120f, 252f, 430f, 600f, 732f, 920f, 666f)
        val verticalStems = listOf(
            // Rizaldy Sr. ♥ Jocelyn vertical heart drop stem!
            TreeGridLayoutEngine.VerticalStemObstacle(x = heartStemX, minY = 60f, maxY = gen1BusY),
            // Gen 2 child drops from Gen 1->2 bus bar
            TreeGridLayoutEngine.VerticalStemObstacle(x = 252f, minY = gen1BusY, maxY = 230f),
            TreeGridLayoutEngine.VerticalStemObstacle(x = 430f, minY = gen1BusY, maxY = 230f),
            TreeGridLayoutEngine.VerticalStemObstacle(x = 600f, minY = gen1BusY, maxY = 230f),
            TreeGridLayoutEngine.VerticalStemObstacle(x = 920f, minY = gen1BusY, maxY = 230f)
        )
        val horizontalBars = listOf(
            TreeGridLayoutEngine.HorizontalBarObstacle(minX = 252f, maxX = 920f, y = gen1BusY)
        )

        val nodeClearance = 49f
        val stemClearance = 16f
        val outerPad = 67f

        val route = TreeGridLayoutEngine.pickObstacleAwareCorridor(
            farX = farX,
            farStartY = farStartY,
            targetX = targetX,
            barY = barY,
            blockingNodeXs = blockingNodeXs,
            verticalStems = verticalStems,
            horizontalBars = horizontalBars,
            nodeClearance = nodeClearance,
            stemClearance = stemClearance,
            outerPad = outerPad,
            preferredJogY = farStartY + 14f
        )

        // 1. Horizontal jog MUST sit strictly above Gen 1->2 horizontal bus bar
        assertTrue("Jog Y (${route.jogY}) must stay strictly above Gen 1->2 bus bar ($gen1BusY)", route.jogY < gen1BusY - 6f)

        // 2. Horizontal jog (farX -> corridorX) MUST NEVER cross Rizaldy Sr. ♥ Jocelyn's heart drop stem!
        val jogMinX = minOf(farX, route.corridorX)
        val jogMaxX = maxOf(farX, route.corridorX)
        val crossesHeartStem = heartStemX > jogMinX + 1f && heartStemX < jogMaxX - 1f
        assertFalse(
            "Pedigree Collapse horizontal jog [$jogMinX..$jogMaxX] at y=${route.jogY} MUST NOT cross Rizaldy Sr. ♥ Jocelyn heart stem at x=$heartStemX!",
            crossesHeartStem
        )

        // 3. Vertical corridor shaft MUST clear every intermediate node circle and vertical stem
        for (nx in blockingNodeXs) {
            assertTrue(
                "Corridor x=${route.corridorX} collides with intermediate node at x=$nx",
                abs(route.corridorX - nx) >= nodeClearance - 0.5f
            )
        }
        for (st in verticalStems) {
            assertTrue(
                "Corridor x=${route.corridorX} overlaps existing vertical stem at x=${st.x}",
                abs(route.corridorX - st.x) >= stemClearance - 0.5f
            )
        }

        // 4. Direction 1 parity: picks a clean nearby internal grid gutter strictly LEFT of the heart stem
        //    (rather than detouring outside the entire family tree) and accurately reports the 1 crossed Gen 1->2 bar!
        assertTrue(
            "Expected clean internal grid gutter strictly left of heart stem ($heartStemX) and inside tree bounds [120..920], got x=${route.corridorX}",
            route.corridorX > blockingNodeXs.minOrNull()!! && route.corridorX < heartStemX
        )
        assertEquals(
            "Expected exactly 1 crossed horizontal bar reported for schematic overpass bridge cutout",
            1,
            route.crossedHorizontalBars.size
        )
        assertEquals(gen1BusY, route.crossedHorizontalBars[0].y, 0.5f)
    }

    @Test
    fun crossGenerationBusY_clearsIntermediateRowCircleAndCaptionCompletely() {
        // Reproduces G1 (Rizaldy Sr.) -> G4 (Select) with G2 (Junnie) sitting directly in the middle
        val g1Y = 96f
        val g2Y = 302f
        val g4Y = 508f
        val captionClearY = 62f
        val topPillClearY = 51f

        val startY = g1Y + captionClearY       // 158f
        val endY = g4Y - topPillClearY         // 457f
        val g2BottomY = g2Y + captionClearY    // 364f (below Junnie's circle & name label)

        // Old naive midpoint (158 + 457) / 2 = 307.5f landed smack inside Junnie's circle (y=302f)!
        val safeBusY = TreeGridLayoutEngine.computeSafeCrossGenBusY(
            startY = startY,
            endY = endY,
            maxIntermediateBottomY = g2BottomY,
            topMargin = 14f,
            bottomMargin = 14f
        )

        assertTrue(
            "Cross-gen horizontal turn ($safeBusY) must sit strictly BELOW intermediate row G2 caption bottom ($g2BottomY + 14)",
            safeBusY >= g2BottomY + 14f - 0.1f
        )
        assertTrue(
            "Cross-gen horizontal turn ($safeBusY) must sit strictly ABOVE child G4 top pill ($endY - 14)",
            safeBusY <= endY - 14f + 0.1f
        )

        // Normal adjacent generation (no intermediate row) keeps exact clean midpoint
        val normalBusY = TreeGridLayoutEngine.computeSafeCrossGenBusY(
            startY = startY,
            endY = g2Y - topPillClearY,
            maxIntermediateBottomY = null
        )
        assertEquals((startY + (g2Y - topPillClearY)) / 2f, normalBusY, 0.01f)
    }

    @Test
    fun singleParentUpwardTrace_reusesCoupleHeartPipeInsteadOfDrawingDuplicateLine() {
        // Reproduces Jhona Marie -> Felisa -> Cencio (and Jhona Marie -> Constante)
        val cencio = Person(id = "cencio", firstName = "Cencio", lastName = "Cabos", gender = "Male", spouseId = "damiana")
        val damiana = Person(id = "damiana", firstName = "Damiana", lastName = "Ahaya", gender = "Female", spouseId = "cencio")
        val felisa = Person(
            id = "felisa", firstName = "Felisa", lastName = "Millare", gender = "Female",
            fatherId = "cencio", motherId = "damiana", spouseId = "constante"
        )
        val constante = Person(id = "constante", firstName = "Constante", lastName = "Millare", suffix = "Jr.", gender = "Male", spouseId = "felisa")
        val jhona = Person(id = "jhona", firstName = "Jhona Marie", lastName = "Millare", gender = "Female", fatherId = "constante", motherId = "felisa")
        val valerie = Person(id = "valerie", firstName = "Valerie Ivy", lastName = "Millare", gender = "Female", fatherId = "constante", motherId = "felisa")

        val family = listOf(cencio, damiana, felisa, constante, jhona, valerie)

        // 1. Focus single grandfather (Jhona Marie -> Felisa -> Cencio)
        val stateToCencio = com.example.btproject2.engine.GenerationBloodlineExplorerEngine.buildState(
            persons = family,
            anchorId = "jhona",
            requestedDirection = com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TraceDirection.ASCENDANTS,
            requestedGenDepth = 3,
            requestedFocusTargetId = "cencio"
        )!!
        assertEquals(2, stateToCencio.animatedEdges.size)
        for (edge in stateToCencio.animatedEdges) {
            assertFalse("Edge ${edge.uId}->${edge.vId} must be upward", edge.isDownward)
            assertTrue(
                "Upward single-parent edge ${edge.uId}->${edge.vId} must reuse couple heart pipe (useCoupleCenter = true) to avoid duplicate ghost lines",
                edge.useCoupleCenter
            )
        }

        // 2. Focus single father (Jhona Marie -> Constante)
        val stateToConstante = com.example.btproject2.engine.GenerationBloodlineExplorerEngine.buildState(
            persons = family,
            anchorId = "jhona",
            requestedDirection = com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TraceDirection.ASCENDANTS,
            requestedGenDepth = 2,
            requestedFocusTargetId = "constante"
        )!!
        val fatherEdge = stateToConstante.animatedEdges.firstOrNull { it.uId == "jhona" && it.vId == "constante" }
        assertNotNull("Expected direct upward edge Jhona Marie -> Constante", fatherEdge)
        assertTrue(
            "Single-parent upward edge Jhona Marie -> Constante must ride the couple heart pipe",
            fatherEdge!!.useCoupleCenter
        )
    }

    @Test
    fun bugarin200MemberClan_zeroNodeOverlapsAndZeroFamilyBusCrossings() {
        val bugarinMembers = BugarinClanData.createMembers()
        assertEquals(200, bugarinMembers.size)

        val layout = TreeGridLayoutEngine.computeLayout(bugarinMembers)
        assertZeroNodeOverlaps(layout)
        assertZeroFamilyBusCrossings(layout)
    }

    private fun buildOjedaCremenUnmarriedMergedDataset(): List<Person> {
        // Father's Tree (Ojeda Family): Rizaldy Sr. ♥ Jocelyn -> [Rica, Junnie, Rizaldy Jr. ♥ Daniella, Jake]
        val roSr = Person(id = "ro_sr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Sr.", gender = "Male", birthDate = "1970-01-01", spouseId = "jocelyn")
        val jocelyn = Person(id = "jocelyn", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", birthDate = "1972-01-01", spouseId = "ro_sr")
        val rica = Person(id = "rica", firstName = "Rica", lastName = "Ojeda", gender = "Female", birthDate = "1994-01-01", fatherId = "ro_sr", motherId = "jocelyn")
        val junnie = Person(id = "junnie", firstName = "Junnie", lastName = "Ojeda", gender = "Male", birthDate = "1996-01-01", fatherId = "ro_sr", motherId = "jocelyn")
        val roJr = Person(id = "ro_jr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Jr.", gender = "Male", birthDate = "1998-01-01", fatherId = "ro_sr", motherId = "jocelyn", spouseId = "daniella")
        val daniella = Person(id = "daniella", firstName = "Daniella", lastName = "Tuazon", gender = "Female", birthDate = "1999-01-01", spouseId = "ro_jr")
        val jake = Person(id = "jake", firstName = "Jake", lastName = "Ojeda", gender = "Male", birthDate = "2001-01-01", fatherId = "ro_sr", motherId = "jocelyn")

        // Mother's Tree (Cremen / Javier Clan): Lolo ♥ Lola -> Arnel ♥ Marites -> [Angelica, Mark, Liza, Paolo, Grace] + kids
        val loloC = Person(id = "lolo_c", firstName = "Lolo", lastName = "Cremen", gender = "Male", birthDate = "1945-01-01", spouseId = "lola_c")
        val lolaC = Person(id = "lola_c", firstName = "Lola", lastName = "Cremen", gender = "Female", birthDate = "1947-01-01", spouseId = "lolo_c")
        val arnel = Person(id = "arnel", firstName = "Arnel", lastName = "Cremen", gender = "Male", birthDate = "1971-01-01", fatherId = "lolo_c", motherId = "lola_c", spouseId = "marites")
        val marites = Person(id = "marites", firstName = "Marites", lastName = "Javier", gender = "Female", birthDate = "1973-01-01", spouseId = "arnel")
        val angelica = Person(id = "angelica", firstName = "Angelica", lastName = "Cremen", gender = "Female", birthDate = "1997-01-01", fatherId = "arnel", motherId = "marites")
        val mark = Person(id = "mark", firstName = "Mark", lastName = "Cremen", gender = "Male", birthDate = "1999-01-01", fatherId = "arnel", motherId = "marites")
        val liza = Person(id = "liza", firstName = "Liza", lastName = "Cremen", gender = "Female", birthDate = "2001-01-01", fatherId = "arnel", motherId = "marites")
        val paolo = Person(id = "paolo", firstName = "Paolo", lastName = "Cremen", gender = "Male", birthDate = "2003-01-01", fatherId = "arnel", motherId = "marites")
        val grace = Person(id = "grace", firstName = "Grace", lastName = "Cremen", gender = "Female", birthDate = "2005-01-01", fatherId = "arnel", motherId = "marites")

        val markKid1 = Person(id = "mk1", firstName = "M1", lastName = "Cremen", gender = "Male", birthDate = "2020-01-01", fatherId = "mark")
        val markKid2 = Person(id = "mk2", firstName = "M2", lastName = "Cremen", gender = "Female", birthDate = "2022-01-01", fatherId = "mark")
        val lizaKid1 = Person(id = "lk1", firstName = "L1", lastName = "Cremen", gender = "Female", birthDate = "2021-01-01", motherId = "liza")

        // Shared Child bridging Ojeda + Cremen via Parent & Child merge (NO spouseId between Junnie & Angelica!)
        val noele = Person(
            id = "noele", firstName = "Noele Rose", lastName = "Javier", gender = "Female", birthDate = "2015-05-10",
            fatherId = "junnie", fatherRelationshipType = "Biological",
            motherId = "angelica", motherRelationshipType = "Biological"
        )

        return listOf(
            roSr, jocelyn, rica, junnie, roJr, daniella, jake,
            loloC, lolaC, arnel, marites, angelica, mark, liza, paolo, grace,
            markKid1, markKid2, lizaKid1, noele
        )
    }

    @Test
    fun unmarriedParentChildMerge_bothBioParentsVisibleZeroHeartZeroSwallowingAndPaginatedClans() {
        val merged = buildOjedaCremenUnmarriedMergedDataset()

        // STEP 0 (Default Folded): Father's Home Tree (focal = Rizaldy Jr. Ojeda)
        val step0 = TreeGridLayoutEngine.computeLayout(
            persons = merged,
            unfoldedClanKeys = emptySet(),
            paginateUnfoldedClans = true,
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(step0)
        assertZeroFamilyBusCrossings(step0)

        // BOTH biological parents MUST be visible above Noele Rose with NO ♥ marriage union!
        val junnie0 = step0.nodeByPersonId["junnie"]
        val angelica0 = step0.nodeByPersonId["angelica"]
        val noele0 = step0.nodeByPersonId["noele"]
        assertNotNull("Biological Father Junnie must be visible at Step 0", junnie0)
        assertNotNull("Biological Mother Angelica must ALWAYS be visible at Step 0 (never folded away!)", angelica0)
        assertNotNull("Shared Child Noele Rose must be visible at Step 0", noele0)
        assertEquals("Both unmarried co-parents must align on same generation row", junnie0!!.genRow, angelica0!!.genRow)
        assertTrue("Father Junnie must sit strictly LEFT of Mother Angelica with clean unmarried gap", angelica0.colSlot - junnie0.colSlot >= 1.50f)
        assertTrue("Shared child Noele Rose must sit strictly below both bio parents", noele0!!.genRow > junnie0.genRow)

        val fakeMarriageBetweenParents = step0.unions.any { u ->
            (u.leftPersonId == "junnie" && u.rightPersonId == "angelica") ||
                (u.leftPersonId == "angelica" && u.rightPersonId == "junnie")
        }
        assertFalse("Unmarried biological parents MUST NEVER get a ♥ marriage union!", fakeMarriageBetweenParents)
        assertTrue(
            "Unmarried co-parent union spec must connect Junnie + Angelica -> Noele Rose",
            step0.unmarriedCoParentUnions.any { it.fatherId == "junnie" && it.motherId == "angelica" && it.childIds.contains("noele") }
        )

        // Folded clan pill MUST sit on Angelica (NOT Noele Rose!), with her extended relatives tucked cleanly away!
        val cremenKey = angelica0.clanPill?.clanKey
        assertNotNull("Angelica must expose her folded Cremen Clan pill", cremenKey)
        assertEquals("Noele Rose must NOT wear Angelica's folded clan pill", null, noele0.clanPill)
        assertFalse("Arnel (Angelica's father) stays folded at Step 0", step0.nodeByPersonId.containsKey("arnel"))
        assertFalse("Mark (Angelica's brother) stays folded at Step 0", step0.nodeByPersonId.containsKey("mark"))

        // STEP 1 (Unfold Cremen Clan -> Direct Parents Only, depth=1, sibPage=0)
        val step1 = TreeGridLayoutEngine.computeLayout(
            persons = merged,
            unfoldedClanKeys = setOf(cremenKey!!),
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(cremenKey to 1),
            clanSiblingPageByKey = mapOf(cremenKey to 0),
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(step1)
        assertZeroFamilyBusCrossings(step1)

        assertTrue("Step 1 must reveal Arnel (Angelica's father)", step1.nodeByPersonId.containsKey("arnel"))
        assertTrue("Step 1 must reveal Marites (Angelica's mother)", step1.nodeByPersonId.containsKey("marites"))
        assertFalse("Step 1 keeps Lolo Cremen folded behind ↑ +1 Gen", step1.nodeByPersonId.containsKey("lolo_c"))
        assertFalse("Step 1 keeps Angelica's siblings folded behind +4 Siblings ›", step1.nodeByPersonId.containsKey("mark"))

        val ctrl1 = step1.clanPaginationControls.first { it.clanKey == cremenKey }
        assertTrue("Must expose ↑ +1 Gen when grandparents exist", ctrl1.hasMoreAncestors)
        assertEquals(4, ctrl1.totalSiblings)
        assertEquals(0, ctrl1.currentSiblingPage)
        assertEquals(2, ctrl1.totalSiblingPages)

        // CRITICAL: Cremen Clan highlight box MUST strictly exclude Junnie and ALL Ojeda members!
        val cremenBox1 = step1.clanBoxes.first { it.clanKey == cremenKey }
        assertEquals(TreeGridLayoutEngine.WingSide.RIGHT, cremenBox1.attachSide)
        val ojedaIds = listOf("ro_sr", "jocelyn", "rica", "junnie", "ro_jr", "daniella", "jake")
        for (oid in ojedaIds) {
            val oNode = step1.nodeByPersonId[oid]!!
            assertTrue(
                "Ojeda member $oid (col=${oNode.colSlot}) must stay STRICTLY LEFT of Cremen Clan box (minCol=${cremenBox1.minColSlot})",
                oNode.colSlot < cremenBox1.minColSlot - 0.5f
            )
        }

        // STEP 2 (Page Siblings Page 1 -> Mark & Liza only, kids auto-folded; then Page 2 -> Paolo & Grace only!)
        val step2p1 = TreeGridLayoutEngine.computeLayout(
            persons = merged,
            unfoldedClanKeys = setOf(cremenKey),
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(cremenKey to 1),
            clanSiblingPageByKey = mapOf(cremenKey to 1),
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(step2p1)
        assertZeroFamilyBusCrossings(step2p1)
        assertTrue(step2p1.nodeByPersonId.containsKey("mark"))
        assertTrue(step2p1.nodeByPersonId.containsKey("liza"))
        assertFalse("Page 1 must hide Page 2 sibling Paolo", step2p1.nodeByPersonId.containsKey("paolo"))
        assertFalse("Page 1 must auto-fold Mark's kids behind +N by default", step2p1.nodeByPersonId.containsKey("mk1"))

        val step2p2 = TreeGridLayoutEngine.computeLayout(
            persons = merged,
            unfoldedClanKeys = setOf(cremenKey),
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(cremenKey to 1),
            clanSiblingPageByKey = mapOf(cremenKey to 2),
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(step2p2)
        assertZeroFamilyBusCrossings(step2p2)
        assertTrue(step2p2.nodeByPersonId.containsKey("paolo"))
        assertTrue(step2p2.nodeByPersonId.containsKey("grace"))
        assertFalse("Page 2 must hide Page 1 sibling Mark", step2p2.nodeByPersonId.containsKey("mark"))

        // STEP 3 (Climb ↑ +1 Gen -> Lolo & Lola Cremen revealed cleanly on Right, zero Ojeda swallowing!)
        val step3 = TreeGridLayoutEngine.computeLayout(
            persons = merged,
            unfoldedClanKeys = setOf(cremenKey),
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(cremenKey to 2),
            clanSiblingPageByKey = mapOf(cremenKey to 1),
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(step3)
        assertZeroFamilyBusCrossings(step3)
        assertTrue("Step 3 must reveal Lolo Cremen", step3.nodeByPersonId.containsKey("lolo_c"))
        assertTrue("Step 3 must reveal Lola Cremen", step3.nodeByPersonId.containsKey("lola_c"))
        val cremenBox3 = step3.clanBoxes.first { it.clanKey == cremenKey }
        val junnie3 = step3.nodeByPersonId["junnie"]!!
        assertTrue("Junnie must remain strictly outside Cremen Clan box at Step 3", junnie3.colSlot < cremenBox3.minColSlot - 0.5f)
    }

    @Test
    fun unmarriedParentChildMerge_mirrorMotherHomeTree_unfoldsFathersOjedaClanStrictlyLeft() {
        val merged = buildOjedaCremenUnmarriedMergedDataset()

        // Switch perspective to Mother's Home Tree (focal = Mark Cremen)
        val step0 = TreeGridLayoutEngine.computeLayout(
            persons = merged,
            unfoldedClanKeys = emptySet(),
            paginateUnfoldedClans = true,
            focalPersonId = "mark"
        )
        assertZeroNodeOverlaps(step0)
        assertZeroFamilyBusCrossings(step0)

        val junnie0 = step0.nodeByPersonId["junnie"]
        val angelica0 = step0.nodeByPersonId["angelica"]
        assertNotNull("Father Junnie must ALWAYS stay visible on Mother's Home Tree", junnie0)
        assertNotNull("Mother Angelica must be visible", angelica0)
        assertTrue("Father Junnie sits strictly LEFT of Mother Angelica", junnie0!!.colSlot < angelica0!!.colSlot - 1.45f)

        val ojedaKey = junnie0.clanPill?.clanKey
        assertNotNull("Junnie must expose folded Ojeda Clan pill on Mother's Home Tree", ojedaKey)

        // Unfold Father's Ojeda Clan strictly LEFT (Step 1 + Page 1 siblings)
        val step2 = TreeGridLayoutEngine.computeLayout(
            persons = merged,
            unfoldedClanKeys = setOf(ojedaKey!!),
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(ojedaKey to 1),
            clanSiblingPageByKey = mapOf(ojedaKey to 1),
            focalPersonId = "mark"
        )
        assertZeroNodeOverlaps(step2)
        assertZeroFamilyBusCrossings(step2)
        val ojedaBox = step2.clanBoxes.first { it.clanKey == ojedaKey }
        assertEquals(TreeGridLayoutEngine.WingSide.LEFT, ojedaBox.attachSide)
        val angelica2 = step2.nodeByPersonId["angelica"]!!
        assertTrue(
            "Mother Angelica (col=${angelica2.colSlot}) must remain strictly RIGHT of Father's Ojeda Clan box (maxCol=${ojedaBox.maxColSlot})",
            angelica2.colSlot > ojedaBox.maxColSlot + 0.5f
        )
    }

    @Test
    fun unmarriedParentChildMerge_searchAutoRevealAndBloodlineTraceZeroFakeHeart() {
        val merged = buildOjedaCremenUnmarriedMergedDataset()

        // 1. Search auto-reveal for Grace Cremen (on Page 2 of Cremen Clan siblings!) from Ojeda Home Tree
        val revealGrace = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = merged,
            targetPersonId = "grace",
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = emptySet(),
            focalPersonId = "ro_jr"
        )
        val revealedLayout = TreeGridLayoutEngine.computeLayout(
            persons = merged,
            unfoldedClanKeys = revealGrace.unfoldedClans,
            foldedUnionIds = revealGrace.foldedUnions,
            paginateUnfoldedClans = true,
            clanGenDepthByKey = revealGrace.clanGenDepthByKey,
            clanSiblingPageByKey = revealGrace.clanSiblingPageByKey,
            unfoldedPaginatedChildUnions = revealGrace.unfoldedPaginatedChildUnions,
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(revealedLayout)
        assertTrue("Search auto-reveal must page directly to Grace Cremen", revealedLayout.nodeByPersonId.containsKey("grace"))

        // 2. Bloodline Trace upward from Noele Rose must NEVER draw a fake ♥ marriage heart between unmarried Junnie & Angelica!
        val traceState = com.example.btproject2.engine.GenerationBloodlineExplorerEngine.buildState(
            persons = merged,
            anchorId = "noele",
            requestedDirection = com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TraceDirection.ASCENDANTS,
            requestedGenDepth = 3
        )!!
        val fakeTraceHeart = traceState.coupleBars.any { ml ->
            (ml.leftId == "junnie" && ml.rightId == "angelica") ||
                (ml.leftId == "angelica" && ml.rightId == "junnie")
        }
        assertFalse("Bloodline Trace must NEVER draw a fake ♥ marriage bar between unmarried co-parents!", fakeTraceHeart)
    }

    @Test
    fun rizaldyLiveTopology_singleFatherAndMarriedMother_cleanSplitWingAndHomeClanToggle() {
        // Exact mirror of Rizaldy Compuesto Ojeda Jr.'s real live Ojeda – Javier Clan database:
        // Junnie C. Ojeda (single) + Angelica J. Cayatano (MARRIED to Mark James!) -> Noele Rose Javier
        val roSr = Person(id = "ro_sr", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1972-01-01", spouseId = "jocelyn")
        val jocelyn = Person(id = "jocelyn", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", birthDate = "1974-01-01", spouseId = "ro_sr")
        val rica = Person(id = "rica", firstName = "Rica", lastName = "Ojeda", gender = "Female", birthDate = "1994-01-01", fatherId = "ro_sr", motherId = "jocelyn")
        val roJr = Person(id = "ro_jr", firstName = "Rizaldy", lastName = "Ojeda Jr.", gender = "Male", birthDate = "1997-01-01", fatherId = "ro_sr", motherId = "jocelyn")
        val junnie = Person(id = "junnie", firstName = "Junnie", lastName = "Ojeda", gender = "Male", birthDate = "1999-01-01", fatherId = "ro_sr", motherId = "jocelyn")
        val noele = Person(id = "noele", firstName = "Noele Rose", lastName = "Javier", gender = "Female", birthDate = "2020-01-01", fatherId = "junnie", motherId = "angelica")

        // Javier Clan (3 generations deep!) + Angelica is MARRIED to Mark James with their own marital child babyM!
        val eduardo = Person(id = "eduardo", firstName = "Eduardo", lastName = "Javier", gender = "Male", birthDate = "1950-01-01", spouseId = "genova")
        val genova = Person(id = "genova", firstName = "Genova", lastName = "Louise", gender = "Female", birthDate = "1952-01-01", spouseId = "eduardo")
        val joselito = Person(id = "joselito", firstName = "Joselito", lastName = "Javier", gender = "Male", birthDate = "1975-01-01", fatherId = "eduardo", motherId = "genova", spouseId = "ang_rose")
        val angRose = Person(id = "ang_rose", firstName = "Angelica Rose", lastName = "Javier", gender = "Female", birthDate = "1976-01-01", spouseId = "joselito")
        val nathan = Person(id = "nathan", firstName = "Nathan Toby", lastName = "Javier", gender = "Male", birthDate = "1997-05-01", fatherId = "joselito", motherId = "ang_rose")
        val angelica = Person(id = "angelica", firstName = "Angelica", lastName = "Cayatano", gender = "Female", birthDate = "2000-01-01", fatherId = "joselito", motherId = "ang_rose", spouseId = "mark_james")
        val markJames = Person(id = "mark_james", firstName = "Mark James", lastName = "A.", gender = "Male", birthDate = "1999-01-01", spouseId = "angelica")
        val babyM = Person(id = "baby_m", firstName = "Baby", lastName = "Mark", gender = "Male", birthDate = "2022-01-01", fatherId = "mark_james", motherId = "angelica")

        val all = listOf(roSr, jocelyn, rica, roJr, junnie, noele, eduardo, genova, joselito, angRose, nathan, angelica, markJames, babyM)

        // Step 0: Initial state — Ojeda open, Javier neatly folded behind Angelica (ZERO disconnected island!)
        val step0 = TreeGridLayoutEngine.computeLayout(
            persons = all,
            unfoldedClanKeys = emptySet(),
            paginateUnfoldedClans = true,
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(step0)
        assertFalse("Joselito (Javier) must start neatly folded, NEVER dumped as disconnected island!", step0.nodeByPersonId.containsKey("joselito"))
        assertTrue("Noele Rose must be visible", step0.nodeByPersonId.containsKey("noele"))
        assertTrue("Mark James (Angelica's real husband) must be visible", step0.nodeByPersonId.containsKey("mark_james"))
        assertTrue("Angelica & Mark James's marital child must stay cleanly attached", step0.nodeByPersonId.containsKey("baby_m"))

        val jun0 = step0.nodeByPersonId["junnie"]!!
        val ang0 = step0.nodeByPersonId["angelica"]!!
        val mark0 = step0.nodeByPersonId["mark_james"]!!
        assertEquals("Junnie, Angelica, and Mark James must align on same row", jun0.genRow, ang0.genRow)
        assertEquals("Mark James must sit on same row as Angelica", ang0.genRow, mark0.genRow)
        assertTrue(
            "Strict inner-facing order [Junnie] · Unmarried · [Angelica ♥ Mark James] (cols=${jun0.colSlot}, ${ang0.colSlot}, ${mark0.colSlot})",
            jun0.colSlot + 1.4f <= ang0.colSlot && ang0.colSlot + 0.9f <= mark0.colSlot
        )
        assertFalse(
            "ZERO fake ♥ between Junnie & Angelica",
            step0.unions.any { (it.leftPersonId == "junnie" && it.rightPersonId == "angelica") || (it.leftPersonId == "angelica" && it.rightPersonId == "junnie") }
        )
        assertTrue(
            "Real ♥ marriage preserved between Angelica & Mark James",
            step0.unions.any { (it.leftPersonId == "angelica" && it.rightPersonId == "mark_james") || (it.leftPersonId == "mark_james" && it.rightPersonId == "angelica") }
        )
        assertTrue(
            "UnmarriedCoParentUnionSpec connects Junnie + Angelica -> Noele Rose",
            step0.unmarriedCoParentUnions.any { it.fatherId == "junnie" && it.motherId == "angelica" && it.childIds.contains("noele") }
        )
        assertEquals("Connected Families bar must list BOTH Ojeda (Home) and Javier", 2, step0.connectedClans.size)
        val ojedaSummary = step0.connectedClans.first { it.isHomeClan }
        val javierSummary = step0.connectedClans.first { !it.isHomeClan }
        assertTrue("Ojeda Home clan starts open", ojedaSummary.isOpen)
        assertFalse("Javier clan starts folded", javierSummary.isOpen)

        // Step 1: Unfold Javier + Siblings (Nathan) + Grandparents (Eduardo & Genova)
        val javierKey = javierSummary.clanKey
        val step1 = TreeGridLayoutEngine.computeLayout(
            persons = all,
            unfoldedClanKeys = setOf(javierKey),
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(javierKey to 2),
            clanSiblingPageByKey = mapOf(javierKey to 1),
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(step1)
        assertTrue("Eduardo & Genova grandparents visible at depth 2", step1.nodeByPersonId.containsKey("eduardo"))
        val nat1 = step1.nodeByPersonId["nathan"]!!
        val mark1 = step1.nodeByPersonId["mark_james"]!!
        val jun1 = step1.nodeByPersonId["junnie"]!!
        assertTrue("Nathan (Angelica's sibling) must sit strictly RIGHT of Mark James!", nat1.colSlot >= mark1.colSlot + 1.0f)
        val jBox = step1.clanBoxes.first { it.clanKey == javierKey }
        assertTrue("Javier box must NEVER wrap Junnie!", jun1.colSlot < jBox.minColSlot - 0.5f)

        // Step 2: Independently fold Ojeda Home Clan (just like prototype!)
        val stepFoldHome = TreeGridLayoutEngine.computeLayout(
            persons = all,
            unfoldedClanKeys = emptySet(),
            foldedHomeClanKeys = setOf(ojedaSummary.clanKey),
            paginateUnfoldedClans = true,
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(stepFoldHome)
        assertFalse("Ojeda parents hidden when Home Clan folded", stepFoldHome.nodeByPersonId.containsKey("ro_sr"))
        assertTrue("Junnie stays visible with folded Ojeda Home pill", stepFoldHome.nodeByPersonId["junnie"]?.clanPill?.isHomeClan == true)
        assertTrue("Angelica stays visible with folded Javier pill", stepFoldHome.nodeByPersonId["angelica"]?.clanPill?.isUnfolded == false)
        assertFalse("Home Clan summary reports isOpen=false when folded", stepFoldHome.connectedClans.first { it.isHomeClan }.isOpen)

        // Step 3: Search Auto-Reveal for Rizaldy Sr. while Home Clan is folded automatically un-folds Ojeda!
        val revealSr = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = all,
            targetPersonId = "ro_sr",
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = emptySet(),
            focalPersonId = "ro_jr",
            currentFoldedHomeClans = setOf(ojedaSummary.clanKey)
        )
        assertFalse("Search auto-reveal must un-fold Ojeda Home Clan for ro_sr", ojedaSummary.clanKey in revealSr.foldedHomeClans)
    }

    @Test
    fun unmarriedCoParents_bothMarriedToOtherSpouses_cleanOuterSpousesAndZeroCrossing() {
        // Scenario 3: Both biological parents are married to OTHER spouses!
        val father = Person(id = "father", firstName = "Carlos", lastName = "Santos", gender = "Male", birthDate = "1985-01-01", spouseId = "wife_a")
        val wifeA = Person(id = "wife_a", firstName = "Elena", lastName = "Santos", gender = "Female", birthDate = "1986-01-01", spouseId = "father")
        val maritalKidA = Person(id = "kid_a", firstName = "Miguel", lastName = "Santos", gender = "Male", birthDate = "2012-01-01", fatherId = "father", motherId = "wife_a")

        val mother = Person(id = "mother", firstName = "Bea", lastName = "Reyes", gender = "Female", birthDate = "1987-01-01", spouseId = "husband_b")
        val husbandB = Person(id = "husband_b", firstName = "Marco", lastName = "Diaz", gender = "Male", birthDate = "1986-01-01", spouseId = "mother")
        val maritalKidB = Person(id = "kid_b", firstName = "Sofia", lastName = "Diaz", gender = "Female", birthDate = "2015-01-01", fatherId = "husband_b", motherId = "mother")

        val sharedChild = Person(id = "shared", firstName = "Lucas", lastName = "Reyes", gender = "Male", birthDate = "2014-01-01", fatherId = "father", motherId = "mother")

        val all = listOf(father, wifeA, maritalKidA, mother, husbandB, maritalKidB, sharedChild)
        val layout = TreeGridLayoutEngine.computeLayout(persons = all, focalPersonId = "father")
        assertZeroNodeOverlaps(layout)
        assertZeroFamilyBusCrossings(layout)

        val hB = layout.nodeByPersonId["husband_b"]!!
        val mom = layout.nodeByPersonId["mother"]!!
        val dad = layout.nodeByPersonId["father"]!!
        val wA = layout.nodeByPersonId["wife_a"]!!
        assertTrue(
            "Outer spouses stay on outer edges, bio co-parents face each other cleanly: [Husband B ♥ Mother] · Unmarried · [Father ♥ Wife A]",
            hB.colSlot < mom.colSlot && mom.colSlot + 1.4f <= dad.colSlot && dad.colSlot < wA.colSlot
        )
        assertTrue(
            "Shared child connects via UnmarriedCoParentUnionSpec",
            layout.unmarriedCoParentUnions.any { it.fatherId == "father" && it.motherId == "mother" && it.childIds == listOf("shared") }
        )
        assertEquals("Father ♥ Wife A only drops maritalKidA", listOf("kid_a"), layout.unions.first { it.leftPersonId == "father" && it.rightPersonId == "wife_a" }.childIds)
        assertEquals("Husband B ♥ Mother only drops maritalKidB", listOf("kid_b"), layout.unions.first { it.leftPersonId == "husband_b" && it.rightPersonId == "mother" }.childIds)
    }

    @Test
    fun unmarriedCoParents_standaloneOneNightStandPartner_zeroEmptyClanPill() {
        // Scenario 4: Standalone one-night stand partner (0 parents/relatives) -> clean Unmarried chip, NO empty clan pill!
        val grandDad = Person(id = "gd", firstName = "Lolo", lastName = "Cruz", gender = "Male", birthDate = "1960-01-01", spouseId = "gm")
        val grandMom = Person(id = "gm", firstName = "Lola", lastName = "Cruz", gender = "Female", birthDate = "1962-01-01", spouseId = "gd")
        val dad = Person(id = "dad", firstName = "Paolo", lastName = "Cruz", gender = "Male", birthDate = "1992-01-01", fatherId = "gd", motherId = "gm")
        val onsMom = Person(id = "ons_mom", firstName = "Tricia", lastName = "Lim", gender = "Female", birthDate = "1993-01-01")
        val baby = Person(id = "baby", firstName = "Mateo", lastName = "Cruz", gender = "Male", birthDate = "2021-01-01", fatherId = "dad", motherId = "ons_mom")

        val standalone = listOf(grandDad, grandMom, dad, onsMom, baby)
        val layout0 = TreeGridLayoutEngine.computeLayout(persons = standalone, focalPersonId = "dad")
        assertZeroNodeOverlaps(layout0)
        assertTrue("One-night stand partner is visible beside father", layout0.nodeByPersonId.containsKey("ons_mom"))
        assertNull("Standalone partner with 0 relatives must NOT get an empty Open Tree pill!", layout0.nodeByPersonId["ons_mom"]!!.clanPill)
        assertTrue("Unmarried union connects Paolo + Tricia -> Mateo", layout0.unmarriedCoParentUnions.any { it.fatherId == "dad" && it.motherId == "ons_mom" })

        // Later, user adds Tricia's parents right inside the same standalone tree -> automatically upgrades to foldable Lim Clan!
        val limDad = Person(id = "lim_dad", firstName = "Henry", lastName = "Lim", gender = "Male", birthDate = "1965-01-01", spouseId = "lim_mom")
        val limMom = Person(id = "lim_mom", firstName = "Susan", lastName = "Lim", gender = "Female", birthDate = "1967-01-01", spouseId = "lim_dad")
        val onsMomWithParents = onsMom.copy(fatherId = "lim_dad", motherId = "lim_mom")
        val upgraded = listOf(grandDad, grandMom, dad, onsMomWithParents, baby, limDad, limMom)
        val layout1 = TreeGridLayoutEngine.computeLayout(persons = upgraded, focalPersonId = "dad")
        assertZeroNodeOverlaps(layout1)
        assertNotNull("Adding Tricia's parents automatically creates foldable Lim Clan pill!", layout1.nodeByPersonId["ons_mom"]!!.clanPill)
        assertEquals("Connected Families bar now surfaces BOTH Cruz & Lim", 2, layout1.connectedClans.size)
    }

    @Test
    fun unmarriedCoParents_multipleUnmarriedPartners_extraCoParentWingAndSearchAutoReveal() {
        // Scenario 5: One person has children with TWO different unmarried partners (each with their own family!)
        val dad = Person(id = "dad", firstName = "Diego", lastName = "Ramos", gender = "Male", birthDate = "1990-01-01")
        val p1Dad = Person(id = "p1_dad", firstName = "Arturo", lastName = "Vega", gender = "Male", birthDate = "1965-01-01")
        val partner1 = Person(id = "p1", firstName = "Clara", lastName = "Vega", gender = "Female", birthDate = "1991-01-01", fatherId = "p1_dad")
        val kid1 = Person(id = "kid1", firstName = "Ana", lastName = "Vega", gender = "Female", birthDate = "2016-01-01", fatherId = "dad", motherId = "p1")

        val p2Dad = Person(id = "p2_dad", firstName = "Ramon", lastName = "Luna", gender = "Male", birthDate = "1964-01-01")
        val partner2 = Person(id = "p2", firstName = "Nina", lastName = "Luna", gender = "Female", birthDate = "1992-01-01", fatherId = "p2_dad")
        val kid2 = Person(id = "kid2", firstName = "Leo", lastName = "Luna", gender = "Male", birthDate = "2019-01-01", fatherId = "dad", motherId = "p2")

        val all = listOf(dad, p1Dad, partner1, kid1, p2Dad, partner2, kid2)

        // Default index 0: Partner 1 (Clara) + kid1 visible; Partner 2 (Nina) & Ramon Luna neatly tucked (NOT leaked as island!)
        val layout0 = TreeGridLayoutEngine.computeLayout(persons = all, focalPersonId = "dad")
        assertZeroNodeOverlaps(layout0)
        assertTrue("Active partner 1 (Clara) is visible", layout0.nodeByPersonId.containsKey("p1"))
        assertTrue("Shared child 1 (Ana) is visible", layout0.nodeByPersonId.containsKey("kid1"))
        assertFalse("Inactive partner 2 (Nina) must NOT leak onto canvas", layout0.nodeByPersonId.containsKey("p2"))
        assertFalse("Inactive partner 2's father must NOT leak as disconnected island!", layout0.nodeByPersonId.containsKey("p2_dad"))
        assertEquals("ExtraCoParentWingSpec emitted with 2 partners", 1, layout0.extraCoParentWings.size)
        assertEquals(2, layout0.extraCoParentWings.first().entries.size)

        // Search Auto-Reveal for Ramon Luna (Partner 2's father!) automatically switches to Partner 2 AND unfolds Luna Clan!
        val revealP2Dad = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = all,
            targetPersonId = "p2_dad",
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = emptySet(),
            focalPersonId = "dad"
        )
        assertEquals("Search must switch activeCoParentIndexByHub to index 1 (Nina)", 1, revealP2Dad.activeCoParentIndexByHub["dad"])
        val layout1 = TreeGridLayoutEngine.computeLayout(
            persons = all,
            unfoldedClanKeys = revealP2Dad.unfoldedClans,
            foldedUnionIds = revealP2Dad.foldedUnions,
            activeCoParentIndexByHub = revealP2Dad.activeCoParentIndexByHub,
            paginateUnfoldedClans = true,
            clanGenDepthByKey = revealP2Dad.clanGenDepthByKey,
            focalPersonId = "dad"
        )
        assertZeroNodeOverlaps(layout1)
        assertTrue("Partner 2 (Nina) is now active", layout1.nodeByPersonId.containsKey("p2"))
        assertTrue("Shared child 2 (Leo) is now visible", layout1.nodeByPersonId.containsKey("kid2"))
        assertTrue("Partner 2's father (Ramon Luna) is now unfolded & visible!", layout1.nodeByPersonId.containsKey("p2_dad"))
    }

    @Test
    fun felvinRicaLiveTopology_soloAndSharedKids_zeroBusCrossingsAndPersistentUnmarriedChipWhenFolded() {
        // Exact mirror of Rizaldy's live Felvin Sapitan · Unmarried · Rica C. Ojeda household + sibling Rizaldy Jr. ♥ Daniella:
        // Felvin has 1 solo child (+1), Felvin + Rica share 2 children (Felvin O. & Sarah), Rica has 3 solo children (+3: Luna, June, Jacob),
        // and Rizaldy Jr. ♥ Daniella sit on the exact same row with 4 children (+4).
        val roSr = Person(id = "ro_sr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Sr.", gender = "Male", birthDate = "1972-01-01", spouseId = "jocelyn")
        val jocelyn = Person(id = "jocelyn", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", birthDate = "1975-01-01", spouseId = "ro_sr")

        val felvin = Person(id = "felvin", firstName = "Felvin", lastName = "Sapitan", gender = "Male", birthDate = "1998-01-01")
        val rica = Person(id = "rica", firstName = "Rica", lastName = "Ojeda", gender = "Female", birthDate = "1999-01-01", fatherId = "ro_sr", motherId = "jocelyn")
        val roJr = Person(id = "ro_jr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Jr.", gender = "Male", birthDate = "2001-01-01", fatherId = "ro_sr", motherId = "jocelyn", spouseId = "daniella")
        val daniella = Person(id = "daniella", firstName = "Daniella", lastName = "Tuazon", gender = "Female", birthDate = "2002-01-01", spouseId = "ro_jr")

        // Felvin's 1 solo child
        val felvinSolo = Person(id = "felvin_solo", firstName = "Marco", lastName = "Sapitan", gender = "Male", birthDate = "2019-01-01", fatherId = "felvin")
        // Felvin + Rica's 2 shared unmarried children
        val felvinJr = Person(id = "felvin_jr", firstName = "Felvin O.", lastName = "Sapitan", gender = "Male", birthDate = "2024-01-01", fatherId = "felvin", motherId = "rica")
        val sarah = Person(id = "sarah", firstName = "Sarah", lastName = "Ojeda", gender = "Female", birthDate = "2026-01-01", fatherId = "felvin", motherId = "rica")
        // Rica's 3 solo children
        val luna = Person(id = "luna", firstName = "Luna", lastName = "Sapitan", gender = "Female", birthDate = "2020-01-01", motherId = "rica")
        val june = Person(id = "june", firstName = "June", lastName = "Sapitan", gender = "Female", birthDate = "2026-02-01", motherId = "rica")
        val jacob = Person(id = "jacob", firstName = "Jacob", lastName = "Ojeda", gender = "Male", birthDate = "2026-03-01", motherId = "rica")

        // Rizaldy Jr. ♥ Daniella's 4 shared children on the same row
        val rdKids = (1..4).map { idx ->
            Person(id = "rd_kid_$idx", firstName = "Kid$idx", lastName = "Ojeda", gender = "Female", birthDate = "202${idx}-01-01", fatherId = "ro_jr", motherId = "daniella")
        }

        val all = listOf(roSr, jocelyn, felvin, rica, roJr, daniella, felvinSolo, felvinJr, sarah, luna, june, jacob) + rdKids

        // 1. ALL 3 unions in Felvin · Unmarried · Rica open simultaneously alongside Rizaldy Jr. ♥ Daniella ->
        //    STRICTLY ZERO node overlaps AND STRICTLY ZERO horizontal/vertical bus crossings!
        val allOpen = TreeGridLayoutEngine.computeLayout(persons = all, foldedUnionIds = emptySet(), focalPersonId = "ro_jr")
        assertZeroNodeOverlaps(allOpen)
        assertZeroFamilyBusCrossings(allOpen)

        val uuOpen = allOpen.unmarriedCoParentUnions.first { it.fatherId == "felvin" && it.motherId == "rica" }
        assertFalse("Shared unmarried union must be open", uuOpen.isFolded)
        assertEquals("Shared unmarried union contains ONLY Felvin O. & Sarah", setOf("felvin_jr", "sarah"), uuOpen.childIds.toSet())

        val felvinSoloUnion = allOpen.unions.first { it.leftPersonId == "felvin" && it.rightPersonId == "felvin" }
        assertEquals("Felvin solo union contains ONLY Marco", listOf("felvin_solo"), felvinSoloUnion.childIds)

        val ricaSoloUnion = allOpen.unions.first { it.leftPersonId == "rica" && it.rightPersonId == "rica" }
        assertEquals("Rica solo union contains ONLY Luna, June, Jacob (NOT mixed with shared kids!)", setOf("luna", "june", "jacob"), ricaSoloUnion.childIds.toSet())

        // Verify strict left-to-right column separation: Felvin solo < Shared kids < Rica solo
        val fSoloX = allOpen.nodeByPersonId["felvin_solo"]!!.colSlot
        val sharedMinX = minOf(allOpen.nodeByPersonId["felvin_jr"]!!.colSlot, allOpen.nodeByPersonId["sarah"]!!.colSlot)
        val sharedMaxX = maxOf(allOpen.nodeByPersonId["felvin_jr"]!!.colSlot, allOpen.nodeByPersonId["sarah"]!!.colSlot)
        val rSoloMinX = listOf("luna", "june", "jacob").minOf { allOpen.nodeByPersonId[it]!!.colSlot }
        assertTrue("Felvin's solo child must sit strictly LEFT of shared children", fSoloX < sharedMinX - 0.9f)
        assertTrue("Rica's solo children must sit strictly RIGHT of shared children", sharedMaxX < rSoloMinX - 0.9f)

        // 2. Unfolding Felvin's +1 via applyFocusFoldToggle MUST NOT auto-fold Felvin + Rica's shared children!
        val initialFolded = setOf(felvinSoloUnion.unionKey, ricaSoloUnion.unionKey)
        val afterTapFelvinPlus1 = TreeGridLayoutEngine.applyFocusFoldToggle(
            persons = all,
            targetUnionKey = felvinSoloUnion.unionKey,
            currentFoldedUnions = initialFolded,
            focalPersonId = "ro_jr"
        )
        assertFalse("Felvin solo union is now open", felvinSoloUnion.unionKey in afterTapFelvinPlus1)
        assertFalse("Felvin + Rica shared union MUST remain open when tapping Felvin's +1!", uuOpen.unionKey in afterTapFelvinPlus1)
        val layoutAfterTap1 = TreeGridLayoutEngine.computeLayout(persons = all, foldedUnionIds = afterTapFelvinPlus1, focalPersonId = "ro_jr")
        assertZeroNodeOverlaps(layoutAfterTap1)
        assertZeroFamilyBusCrossings(layoutAfterTap1)

        // 3. Folding Felvin + Rica's shared union (e.g. tapping − or Focus-Folding when opening Rizaldy Jr. ♥ Daniella)
        //    MUST KEEP UnmarriedCoParentUnionSpec emitted with isFolded=true and hiddenDescendantCount=2 (NEVER blank gap!)
        val foldedUnmarriedLayout = TreeGridLayoutEngine.computeLayout(
            persons = all,
            foldedUnionIds = setOf(uuOpen.unionKey, felvinSoloUnion.unionKey, ricaSoloUnion.unionKey),
            focalPersonId = "ro_jr"
        )
        assertZeroNodeOverlaps(foldedUnmarriedLayout)
        assertZeroFamilyBusCrossings(foldedUnmarriedLayout)
        val uuFolded = foldedUnmarriedLayout.unmarriedCoParentUnions.firstOrNull { it.fatherId == "felvin" && it.motherId == "rica" }
        assertNotNull("Unmarried chip MUST stay visible even when shared children are folded!", uuFolded)
        assertTrue("Unmarried union reports isFolded=true", uuFolded!!.isFolded)
        assertEquals("Unmarried fold bubble shows exact count +2", 2, uuFolded.hiddenDescendantCount)
        assertEquals("Rica's solo bubble shows exact +3 (NOT +5!)", 3, foldedUnmarriedLayout.unions.first { it.leftPersonId == "rica" }.hiddenDescendantCount)
        assertEquals("Felvin's solo bubble shows exact +1", 1, foldedUnmarriedLayout.unions.first { it.leftPersonId == "felvin" }.hiddenDescendantCount)
    }

    @Test
    fun paginatedClan_withGrandparentSideBranches_showAllRevealsEveryCountedMemberZeroOverlap() {
        // Exact mirror of Javier Clan (9 additional members):
        // Eduardo ♥ Genova (2) -> Joselito ♥ Angelica Rose (2) -> Angelica (bridge) & Nathan ♥ Isabella (2) [6 compact]
        //                      -> Aunt Elena ♥ Uncle Ramon (2) -> Cousin Miguel (1) [3 side-branch = 9 total!]
        val roSr = Person(id = "ro_sr", firstName = "Rizaldy", lastName = "Ojeda", suffix = "Sr.", gender = "Male", birthDate = "1972-01-01", spouseId = "jocelyn")
        val jocelyn = Person(id = "jocelyn", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", birthDate = "1975-01-01", spouseId = "ro_sr")
        val junnie = Person(id = "junnie", firstName = "Junnie", lastName = "Ojeda", gender = "Male", birthDate = "2000-01-01", fatherId = "ro_sr", motherId = "jocelyn")

        val eduardo = Person(id = "eduardo", firstName = "Eduardo", lastName = "Javier", gender = "Male", birthDate = "1950-01-01", spouseId = "genova")
        val genova = Person(id = "genova", firstName = "Genova", lastName = "Cruz", gender = "Female", birthDate = "1952-01-01", spouseId = "eduardo")
        val joselito = Person(id = "joselito", firstName = "Joselito", lastName = "Javier", gender = "Male", birthDate = "1976-01-01", fatherId = "eduardo", motherId = "genova", spouseId = "ang_rose")
        val angRose = Person(id = "ang_rose", firstName = "Angelica Rose", lastName = "Cayatano", gender = "Female", birthDate = "1977-01-01", spouseId = "joselito")
        val angelica = Person(id = "angelica", firstName = "Angelica", lastName = "Cayatano", gender = "Female", birthDate = "2000-01-01", fatherId = "joselito", motherId = "ang_rose", spouseId = "mark")
        val mark = Person(id = "mark", firstName = "Mark James", lastName = "Abad", gender = "Male", birthDate = "1999-01-01", spouseId = "angelica")
        val nathan = Person(id = "nathan", firstName = "Nathan", lastName = "Javier", gender = "Male", birthDate = "1997-01-01", fatherId = "joselito", motherId = "ang_rose", spouseId = "isabella")
        val isabella = Person(id = "isabella", firstName = "Isabella", lastName = "Cruz", gender = "Female", birthDate = "1997-02-01", spouseId = "nathan")

        // 3 side-branch relatives under Eduardo ♥ Genova (Aunt + Uncle + Cousin)
        val auntElena = Person(id = "aunt_elena", firstName = "Elena", lastName = "Javier", gender = "Female", birthDate = "1979-01-01", fatherId = "eduardo", motherId = "genova", spouseId = "uncle_ramon")
        val uncleRamon = Person(id = "uncle_ramon", firstName = "Ramon", lastName = "Santos", gender = "Male", birthDate = "1978-01-01", spouseId = "aunt_elena")
        val cousinMiguel = Person(id = "cousin_miguel", firstName = "Miguel", lastName = "Santos", gender = "Male", birthDate = "2004-01-01", fatherId = "uncle_ramon", motherId = "aunt_elena")

        val noele = Person(id = "noele", firstName = "Noele Rose", lastName = "Javier", gender = "Female", birthDate = "2015-01-01", fatherId = "junnie", motherId = "angelica")

        val all = listOf(
            roSr, jocelyn, junnie, eduardo, genova, joselito, angRose, angelica, mark, nathan, isabella,
            auntElena, uncleRamon, cousinMiguel, noele
        )

        val base = TreeGridLayoutEngine.computeLayout(persons = all, paginateUnfoldedClans = true, focalPersonId = "junnie")
        val javierKey = base.connectedClans.first { !it.isHomeClan }.clanKey
        assertEquals("Javier clan total memberCount = 9", 9, base.connectedClans.first { !it.isHomeClan }.memberCount)

        // Compact mode with Grandparents + Siblings open shows 6/9 and advertises hiddenSideMemberCount = 3
        val compact = TreeGridLayoutEngine.computeLayout(
            persons = all,
            unfoldedClanKeys = setOf(javierKey),
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(javierKey to 2),
            clanSiblingPageByKey = mapOf(javierKey to 1),
            focalPersonId = "junnie"
        )
        assertZeroNodeOverlaps(compact)
        assertZeroFamilyBusCrossings(compact)
        val compactCtrl = compact.clanPaginationControls.first { it.clanKey == javierKey }
        assertEquals(6, compactCtrl.shownMemberCount)
        assertEquals(9, compactCtrl.totalMemberCount)
        assertEquals(3, compactCtrl.hiddenSideMemberCount)
        assertFalse(compactCtrl.isFullExpanded)

        // Full Expanded mode ("+3 More ▸") reveals ALL 9/9 members with ZERO overlaps & ZERO bus crossings!
        val full = TreeGridLayoutEngine.computeLayout(
            persons = all,
            unfoldedClanKeys = setOf(javierKey),
            paginateUnfoldedClans = true,
            fullExpandedClanKeys = setOf(javierKey),
            focalPersonId = "junnie"
        )
        assertZeroNodeOverlaps(full)
        assertZeroFamilyBusCrossings(full)
        val fullCtrl = full.clanPaginationControls.first { it.clanKey == javierKey }
        assertTrue(fullCtrl.isFullExpanded)
        assertEquals("All 9/9 Javier clan members must now be visible!", 9, fullCtrl.shownMemberCount)
        assertTrue(full.nodeByPersonId.containsKey("aunt_elena"))
        assertTrue(full.nodeByPersonId.containsKey("uncle_ramon"))
        assertTrue(full.nodeByPersonId.containsKey("cousin_miguel"))

        // Search Auto-Reveal for Cousin Miguel automatically enables fullExpandedClanKeys for Javier!
        val reveal = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = all,
            targetPersonId = "cousin_miguel",
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = emptySet(),
            focalPersonId = "junnie"
        )
        assertTrue("Search auto-reveal must full-expand Javier Clan for side-branch cousin", javierKey in reveal.fullExpandedClanKeys)
    }
}
