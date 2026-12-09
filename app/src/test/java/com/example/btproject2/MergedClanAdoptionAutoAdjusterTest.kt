package com.example.btproject2

import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.engine.TreeOrthogonalLineRouter
import com.example.btproject2.engine.TreeOrthogonalLineRouter.AdoptiveHighwayChoice
import com.example.btproject2.engine.TreeOrthogonalLineRouter.AdoptiveRouteRequest
import com.example.btproject2.engine.TreeOrthogonalLineRouter.CorridorTrackRequest
import com.example.btproject2.engine.TreeOrthogonalLineRouter.HSegment
import com.example.btproject2.engine.TreeOrthogonalLineRouter.ObstacleBox
import com.example.btproject2.engine.TreeOrthogonalLineRouter.VSegment
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MergedClanAdoptionAutoAdjusterTest {

    private val dp = 1f
    private val r = 27f

    private fun buildLayout(maxGen: Int, tracks: List<CorridorTrackRequest>): Pair<TreeOrthogonalLineRouter.DynamicRowLayout, Map<Int, TreeOrthogonalLineRouter.CorridorLanePlan>> {
        val byCh = tracks.groupBy { it.corridorKey }
        val plans = byCh.mapValues { (_, list) -> TreeOrthogonalLineRouter.scheduleCorridorLanes(list, dp) }
        val reqH = plans.mapValues { it.value.totalRequiredHeightPx }
        val rowLayout = TreeOrthogonalLineRouter.computeUnifiedRowLayout(
            maxGenRow = maxGen,
            marginTopPx = 56f,
            baseRowPitchPx = 156f,
            medallionRadiusPx = r,
            maxTopOverhangByGen = (0..maxGen).associateWith { 32f },
            maxBottomDepthByGen = (0..maxGen).associateWith { 76f },
            channelRequiredHeightByIdx = reqH,
            dp = dp
        )
        return rowLayout to plans
    }

    private fun resolveChannelY(
        rowLayout: TreeOrthogonalLineRouter.DynamicRowLayout,
        plans: Map<Int, TreeOrthogonalLineRouter.CorridorLanePlan>,
        chIdx: Int,
        trackId: String
    ): Float? {
        val plan = plans[chIdx] ?: return null
        val off = plan.laneCenterOffsetYByTrackId[trackId] ?: return null
        val chTop = rowLayout.channelTop(chIdx)
        val chBot = rowLayout.channelBottom(chIdx)
        val avail = (chBot - chTop).coerceAtLeast(0f)
        val bandTop = if (avail > plan.totalRequiredHeightPx) chTop + (avail - plan.totalRequiredHeightPx) * 0.45f else chTop
        return bandTop + off
    }

    private fun makeObstacle(id: String, cx: Float, nodeY: Float): ObstacleBox {
        val cy = nodeY - 18f
        return ObstacleBox(
            id = id,
            left = cx - 46f,
            top = cy - r - 22f,
            right = cx + 46f,
            bottom = cy + r + 38f,
            nameLeft = cx - 42f,
            nameTop = cy + r + 2f,
            nameRight = cx + 42f,
            nameBottom = cy + r + 38f
        )
    }

    @Test
    fun guard1_adjacentRowClearSpan_usesMiddleCorridorInsteadOfBottomLoopOrOutsideSky() {
        // Carmella (x=320, row 1) -> Francis (x=400, row 2): dx = +80dp (< 1 column step), NO bio parents, inside Santos box [260..540]
        val template = AdoptiveRouteRequest(
            id = "adopt:carmella:francis",
            primaryAdopterId = "carmella",
            coAdopterId = null,
            childId = "francis",
            adopterGenRow = 1,
            childGenRow = 2,
            adopterX = 320f,
            adopterCenterY = 0f,
            adopterTopRimY = 0f,
            adopterBottomStartY = 0f,
            isJointSameRow = false,
            childX = 400f,
            childCenterY = 0f,
            childTopEntryY = 0f,
            pillLabel = "Legal Adoptive · RA 11642",
            pillWidthPx = 132f,
            childHasBioTopStem = false,
            hasIntermediateCardsBetween = false,
            maxDirectMiddleSpanPx = 152f,
            hostClanMinX = 260f,
            hostClanMaxX = 540f
        )

        // Test BOTH bottom-row folded (maxGen=2) AND unfolded with Gen 4 below (maxGen=3)
        for (maxGen in listOf(2, 3)) {
            val adoptTracks = TreeOrthogonalLineRouter.buildAdoptiveChannelTrackRequests(
                requests = listOf(template),
                maxGenRow = maxGen,
                hasChildrenBelowChildRow = false,
                medallionRadiusPx = r,
                dp = dp
            )
            val (rowLayout, plans) = buildLayout(maxGen, adoptTracks)
            val aY = rowLayout.nodeY(1)
            val cY = rowLayout.nodeY(2)
            val req = template.copy(
                adopterCenterY = aY - 18f,
                adopterTopRimY = aY - 18f - r - 20f,
                adopterBottomStartY = aY - 18f + r + 38f,
                childCenterY = cY - 18f,
                childTopEntryY = cY - 18f - r - 4f
            )
            val obstacles = listOf(
                makeObstacle("leon", 180f, aY),
                makeObstacle("carmella", 320f, aY),
                makeObstacle("louiss", 190f, cY),
                makeObstacle("francis", 400f, cY)
            )
            val bioV = listOf(
                VSegment("bus:bridge", "bus:bridge", 250f, aY - 18f, (aY + cY) / 2f),
                VSegment("bus:bridge", "bus:bridge", 190f, (aY + cY) / 2f, cY - 18f - r - 4f)
            )
            val bioH = listOf(
                HSegment("bus:bridge", "bus:bridge", 190f, 250f, (aY + cY) / 2f)
            )

            val routed = TreeOrthogonalLineRouter.routeAdoptiveConnectorsUnified(
                requests = listOf(req),
                maxGenRow = maxGen,
                hasChildrenBelowChildRow = false,
                rowLayout = rowLayout,
                channelTrackYResolver = { ch, tid -> resolveChannelY(rowLayout, plans, ch, tid) },
                obstacles = obstacles,
                bioHorizSegments = bioH,
                bioVertSegments = bioV,
                medallionRadiusPx = r,
                dp = dp
            ).single()

            assertEquals("maxGen=$maxGen must choose MIDDLE_CORRIDOR (no giant bottom loop or sky escape!)", AdoptiveHighwayChoice.MIDDLE_CORRIDOR, routed.highwayChoice)
            assertEquals("Must have 0 crossings", 0, routed.crossingCount)
            assertTrue(
                "Adopted-only child must land cleanly on top-center (endX=${routed.endDot.x}, expected=${req.childX})",
                abs(routed.endDot.x - req.childX) < 1f
            )
            assertTrue(
                "All points must stay strictly inside Santos clan box [260..540]",
                routed.points.all { it.x in 258f..542f }
            )
            assertTrue(
                "Line must NEVER loop underneath Francis's bottom caption (maxY=${routed.points.maxOf { it.y }}, childCenterY=${req.childCenterY})",
                routed.points.maxOf { it.y } < req.childCenterY
            )
        }
    }

    @Test
    fun guard1_crossBranchUncleAdoption_preservesUpperSkyAndUnderneathBottomUntouched() {
        val crossBranchReq = AdoptiveRouteRequest(
            id = "adopt:roberto:francis",
            primaryAdopterId = "roberto",
            coAdopterId = null,
            childId = "francis",
            adopterGenRow = 1,
            childGenRow = 2,
            adopterX = 520f,
            adopterCenterY = 0f,
            adopterTopRimY = 0f,
            adopterBottomStartY = 0f,
            isJointSameRow = false,
            childX = 320f,
            childCenterY = 0f,
            childTopEntryY = 0f,
            pillLabel = "Relative Adoption",
            pillWidthPx = 112f,
            hasIntermediateCardsBetween = true,
            maxDirectMiddleSpanPx = 152f
        )

        val (choiceBottom, _) = TreeOrthogonalLineRouter.chooseHighwayChannelForAdoptive(
            req = crossBranchReq,
            maxGenRow = 2,
            hasChildrenBelowChildRow = false,
            medallionRadiusPx = r
        )
        assertEquals("Bottom-row cross-branch adoption must keep UNDERNEATH_BOTTOM untouched", AdoptiveHighwayChoice.UNDERNEATH_BOTTOM, choiceBottom)

        val (choiceSky, _) = TreeOrthogonalLineRouter.chooseHighwayChannelForAdoptive(
            req = crossBranchReq,
            maxGenRow = 3,
            hasChildrenBelowChildRow = false,
            medallionRadiusPx = r
        )
        assertEquals("Cross-branch adoption with Gen 4 below must keep UPPER_SKY untouched", AdoptiveHighwayChoice.UPPER_SKY, choiceSky)
    }

    @Test
    fun guard3_overlappingBioStem_autoPushesMiddleCorridorSidewaysInsideHostClanBounds() {
        // Biological stem sits right on x=320 (Carmella & Francis both at x=320!) -> Guard 3 must auto-push >= 13dp sideways inside [260..420]!
        val template = AdoptiveRouteRequest(
            id = "adopt:carmella:francis_push",
            primaryAdopterId = "carmella",
            coAdopterId = null,
            childId = "francis",
            adopterGenRow = 1,
            childGenRow = 2,
            adopterX = 320f,
            adopterCenterY = 0f,
            adopterTopRimY = 0f,
            adopterBottomStartY = 0f,
            isJointSameRow = false,
            childX = 320f,
            childCenterY = 0f,
            childTopEntryY = 0f,
            pillLabel = "Legal Adoptive · RA 11642",
            pillWidthPx = 132f,
            childHasBioTopStem = false,
            hasIntermediateCardsBetween = false,
            maxDirectMiddleSpanPx = 152f,
            hostClanMinX = 260f,
            hostClanMaxX = 420f
        )
        val tracks = TreeOrthogonalLineRouter.buildAdoptiveChannelTrackRequests(listOf(template), 3, false, r, dp)
        val (rowLayout, plans) = buildLayout(3, tracks)
        val aY = rowLayout.nodeY(1)
        val cY = rowLayout.nodeY(2)
        val req = template.copy(
            adopterCenterY = aY - 18f,
            adopterTopRimY = aY - 18f - r - 20f,
            adopterBottomStartY = aY - 18f + r + 38f,
            childCenterY = cY - 18f,
            childTopEntryY = cY - 18f - r - 4f
        )
        val blockingBioStem = listOf(
            VSegment("bio:blocker", "bio:blocker", 320f, req.adopterBottomStartY - 4f, req.childTopEntryY + 4f)
        )
        val routed = TreeOrthogonalLineRouter.routeAdoptiveConnectorsUnified(
            requests = listOf(req),
            maxGenRow = 3,
            hasChildrenBelowChildRow = false,
            rowLayout = rowLayout,
            channelTrackYResolver = { ch, tid -> resolveChannelY(rowLayout, plans, ch, tid) },
            obstacles = listOf(makeObstacle("carmella", 320f, aY), makeObstacle("francis", 320f, cY)),
            bioHorizSegments = emptyList(),
            bioVertSegments = blockingBioStem,
            medallionRadiusPx = r,
            dp = dp
        ).single()

        assertEquals(AdoptiveHighwayChoice.MIDDLE_CORRIDOR, routed.highwayChoice)
        val newH = mutableListOf<HSegment>()
        val newV = mutableListOf<VSegment>()
        TreeOrthogonalLineRouter.extractSegmentsFromPolyline(req.id, req.id, routed.points, newH, newV)
        assertTrue(
            "Auto-pushed vertical segment must stay >= ${TreeOrthogonalLineRouter.VERTICAL_PERSONAL_SPACE_DP}dp away from blocking bio stem at x=320",
            newV.all { v -> abs(v.x - 320f) >= TreeOrthogonalLineRouter.VERTICAL_PERSONAL_SPACE_DP - 0.5f || v.maxY <= req.adopterBottomStartY + 1f || v.minY >= req.childTopEntryY - 1f }
        )
        assertTrue(
            "Auto-pushed route must remain clamped inside host clan [260..420]",
            routed.points.all { it.x in 258f..422f }
        )
    }

    @Test
    fun guard3_fourParentMaxedChild_keepsBioTopCenterClearAndUsesShoulderRim() {
        val template = AdoptiveRouteRequest(
            id = "adopt:4parent",
            primaryAdopterId = "carmella",
            coAdopterId = null,
            childId = "francis",
            adopterGenRow = 1,
            childGenRow = 2,
            adopterX = 320f,
            adopterCenterY = 0f,
            adopterTopRimY = 0f,
            adopterBottomStartY = 0f,
            isJointSameRow = false,
            childX = 340f,
            childCenterY = 0f,
            childTopEntryY = 0f,
            pillLabel = "Legal Adoptive · RA 11642",
            pillWidthPx = 132f,
            childHasBioTopStem = true, // 2 bio parents already occupy top-center!
            hasIntermediateCardsBetween = false,
            maxDirectMiddleSpanPx = 152f
        )
        val tracks = TreeOrthogonalLineRouter.buildAdoptiveChannelTrackRequests(listOf(template), 2, false, r, dp)
        val (rowLayout, plans) = buildLayout(2, tracks)
        val aY = rowLayout.nodeY(1)
        val cY = rowLayout.nodeY(2)
        val req = template.copy(
            adopterCenterY = aY - 18f,
            adopterTopRimY = aY - 18f - r - 20f,
            adopterBottomStartY = aY - 18f + r + 38f,
            childCenterY = cY - 18f,
            childTopEntryY = cY - 18f - r - 4f
        )
        val routed = TreeOrthogonalLineRouter.routeAdoptiveConnectorsUnified(
            requests = listOf(req),
            maxGenRow = 2,
            hasChildrenBelowChildRow = false,
            rowLayout = rowLayout,
            channelTrackYResolver = { ch, tid -> resolveChannelY(rowLayout, plans, ch, tid) },
            obstacles = listOf(makeObstacle("carmella", 320f, aY), makeObstacle("francis", 340f, cY)),
            bioHorizSegments = emptyList(),
            bioVertSegments = listOf(VSegment("bio:top", "bio:top", 340f, aY + 20f, req.childTopEntryY)),
            medallionRadiusPx = r,
            dp = dp
        ).single()

        assertTrue(
            "4-parent maxed child must NOT land on bio top-center (endX=${routed.endDot.x}, childX=${req.childX})",
            abs(routed.endDot.x - req.childX) >= 11f
        )
    }

    @Test
    fun guard4_mergedClanWithAdoptiveChild_keepsBothOpenLinksIntactAndBuildsTrue2BoxVennOverlap() {
        // Mirror live Santos – Cremen Clan with Leon ♥ Carmella, biological son Louiss, and Carmella's sole adoptive son Francis
        val ferdinand = Person(id = "c_ferd", firstName = "Ferdinand", lastName = "Cremen", gender = "Male", birthDate = "1972-11-10", spouseId = "c_imelda")
        val imelda = Person(id = "c_imelda", firstName = "Imelda", lastName = "Cremen", gender = "Female", birthDate = "1973-07-16", spouseId = "c_ferd")
        val gabriel = Person(id = "c_gab", firstName = "Gabriel", lastName = "Cremen", gender = "Male", birthDate = "1993-04-04", fatherId = "c_ferd", motherId = "c_imelda")
        val leon = Person(id = "c_leon", firstName = "Leon", lastName = "Cremen", gender = "Male", birthDate = "1995-01-12", fatherId = "c_ferd", motherId = "c_imelda", spouseId = "s_carmella")

        val juan = Person(id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952-03-01", spouseId = "s_maria")
        val maria = Person(id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1954-05-05", spouseId = "s_juan")
        val carmella = Person(id = "s_carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1998-06-10", fatherId = "s_juan", motherId = "s_maria", spouseId = "c_leon")
        val roberto = Person(id = "s_roberto", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1975-08-08", fatherId = "s_juan", motherId = "s_maria")
        val miguel = Person(id = "s_miguel", firstName = "Miguel", lastName = "Santos", gender = "Male", birthDate = "2002-09-09", fatherId = "s_roberto")

        val louiss = Person(id = "b_louiss", firstName = "Louiss", lastName = "Cremen", gender = "Male", birthDate = "2018-02-14", fatherId = "c_leon", motherId = "s_carmella")
        val francis = Person(id = "b_francis", firstName = "Francis", lastName = "Santos", gender = "Male", birthDate = "2018-11-20", adoptiveMotherId = "s_carmella")

        val persons = listOf(ferdinand, imelda, gabriel, leon, juan, maria, carmella, roberto, miguel, louiss, francis)
        val bridgeIds = setOf("c_leon", "s_carmella")

        // 1. Folded initial state: BOTH Open Cremen Tree & Open Santos Tree pills must stay intact!
        val initHome = TreeGridLayoutEngine.computeInitialFoldedHomeClans(persons, focalPersonId = "s_carmella", mergedBridgePersonIds = bridgeIds)
        val folded = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            unfoldedClanKeys = emptySet(),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = "s_carmella",
            foldedHomeClanKeys = initHome,
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        val leonPill = folded.nodeByPersonId["c_leon"]?.clanPill
        val carmellaPill = folded.nodeByPersonId["s_carmella"]?.clanPill
        assertNotNull("Leon MUST keep Open Cremen Tree pill even after Francis is added", leonPill)
        assertNotNull("Carmella MUST keep Open Santos Tree pill even after Francis is added", carmellaPill)
        assertFalse("Leon's Cremen pill starts folded", leonPill!!.isUnfolded)
        assertFalse("Carmella's Santos pill starts folded", carmellaPill!!.isUnfolded)
        assertTrue("Louiss and Francis remain visible under the founding bridge", folded.nodeByPersonId.containsKey("b_louiss") && folded.nodeByPersonId.containsKey("b_francis"))

        // 2. Both clans open simultaneously: EXACTLY 2 clanBoxes (ZERO 3rd box!) with Row-Aware Venn Overlap!
        val inLawKey = if (leonPill.isHomeClan) carmellaPill.clanKey else leonPill.clanKey
        val bothOpen = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            unfoldedClanKeys = setOf(inLawKey),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = "s_carmella",
            foldedHomeClanKeys = emptySet(),
            fullExpandedClanKeys = setOf(inLawKey),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        assertEquals("Must emit EXACTLY 2 clan boxes (Cremen + Santos, ZERO artificial 3rd box!)", 2, bothOpen.clanBoxes.size)
        val cremenBox = bothOpen.clanBoxes.first { it.attachSide == TreeGridLayoutEngine.WingSide.LEFT }
        val santosBox = bothOpen.clanBoxes.first { it.attachSide == TreeGridLayoutEngine.WingSide.RIGHT }

        val leonNode = bothOpen.nodeByPersonId["c_leon"]!!
        val carmellaNode = bothOpen.nodeByPersonId["s_carmella"]!!
        val louissNode = bothOpen.nodeByPersonId["b_louiss"]!!
        val francisNode = bothOpen.nodeByPersonId["b_francis"]!!

        // Gen 1 (row 0): Ancestral parents stay 100% disjoint!
        val cremenGen1 = cremenBox.rowSpans.first { it.genRow == 0 }
        val santosGen1 = santosBox.rowSpans.first { it.genRow == 0 }
        assertTrue("Gen 1 Cremen (${cremenGen1.maxColSlot}) must stay strictly left of Gen 1 Santos (${santosGen1.minColSlot})", cremenGen1.maxColSlot < santosGen1.minColSlot)

        // Gen 2 (bridge row): Because Leon ♥ Carmella are MARRIED, BOTH boxes wrap BOTH spouses!
        val cremenBridgeRow = cremenBox.rowSpans.first { it.genRow == leonNode.genRow }
        val santosBridgeRow = santosBox.rowSpans.first { it.genRow == carmellaNode.genRow }
        assertEquals("Married Cremen box steps to include Carmella", "s_carmella", cremenBox.steppedBridgeSpouseId)
        assertEquals("Married Santos box steps to include Leon", "c_leon", santosBox.steppedBridgeSpouseId)
        assertTrue("Married Cremen bridge row wraps BOTH Leon & Carmella", carmellaNode.colSlot in cremenBridgeRow.minColSlot..cremenBridgeRow.maxColSlot)
        assertTrue("Married Santos bridge row wraps BOTH Leon & Carmella", leonNode.colSlot in santosBridgeRow.minColSlot..santosBridgeRow.maxColSlot)

        // Gen 3 (children row): Louiss exists inside BOTH paternal Cremen AND maternal Santos! Francis sits inside Santos!
        val cremenChildRow = cremenBox.rowSpans.first { it.genRow == louissNode.genRow }
        val santosChildRow = santosBox.rowSpans.first { it.genRow == louissNode.genRow }
        assertTrue("Louiss MUST exist inside paternal Cremen box", louissNode.colSlot in cremenChildRow.minColSlot..cremenChildRow.maxColSlot)
        assertTrue("Louiss MUST exist inside maternal Santos box", louissNode.colSlot in santosChildRow.minColSlot..santosChildRow.maxColSlot)
        assertTrue("Francis (Carmella's adoptive son) MUST exist inside Santos box", francisNode.colSlot in santosChildRow.minColSlot..santosChildRow.maxColSlot)
    }

    @Test
    fun guard4_unmarriedCoParentBridge_excludesUnmarriedPartnerFromOppositeBoxWhileSharingLouissInBoth() {
        val ferdinand = Person(id = "c_ferd", firstName = "Ferdinand", lastName = "Cremen", gender = "Male", birthDate = "1972-11-10", spouseId = "c_imelda")
        val imelda = Person(id = "c_imelda", firstName = "Imelda", lastName = "Cremen", gender = "Female", birthDate = "1973-07-16", spouseId = "c_ferd")
        val leon = Person(id = "c_leon", firstName = "Leon", lastName = "Cremen", gender = "Male", birthDate = "1995-01-12", fatherId = "c_ferd", motherId = "c_imelda")

        val juan = Person(id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952-03-01", spouseId = "s_maria")
        val maria = Person(id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1954-05-05", spouseId = "s_juan")
        val carmella = Person(id = "s_carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1998-06-10", fatherId = "s_juan", motherId = "s_maria")

        val louiss = Person(id = "b_louiss", firstName = "Louiss", lastName = "Cremen", gender = "Male", birthDate = "2018-02-14", fatherId = "c_leon", motherId = "s_carmella")

        val persons = listOf(ferdinand, imelda, leon, juan, maria, carmella, louiss)
        val bridgeIds = setOf("c_leon", "s_carmella")
        val folded = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = "s_carmella",
            foldedHomeClanKeys = TreeGridLayoutEngine.computeInitialFoldedHomeClans(persons, focalPersonId = "s_carmella", mergedBridgePersonIds = bridgeIds),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        val inLawKey = listOfNotNull(
            folded.nodeByPersonId["c_leon"]?.clanPill,
            folded.nodeByPersonId["s_carmella"]?.clanPill
        ).first { !it.isHomeClan }.clanKey

        val bothOpen = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            unfoldedClanKeys = setOf(inLawKey),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = "s_carmella",
            foldedHomeClanKeys = emptySet(),
            fullExpandedClanKeys = setOf(inLawKey),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        assertEquals(2, bothOpen.clanBoxes.size)
        val cremenBox = bothOpen.clanBoxes.first { it.attachSide == TreeGridLayoutEngine.WingSide.LEFT }
        val santosBox = bothOpen.clanBoxes.first { it.attachSide == TreeGridLayoutEngine.WingSide.RIGHT }
        val leonNode = bothOpen.nodeByPersonId["c_leon"]!!
        val carmellaNode = bothOpen.nodeByPersonId["s_carmella"]!!
        val louissNode = bothOpen.nodeByPersonId["b_louiss"]!!

        // Unmarried partners MUST NEVER enter the opposite clan's box!
        assertNull("Unmarried Cremen box must NOT step to include Carmella", cremenBox.steppedBridgeSpouseId)
        assertNull("Unmarried Santos box must NOT step to include Leon", santosBox.steppedBridgeSpouseId)
        val cremenGen2 = cremenBox.rowSpans.first { it.genRow == leonNode.genRow }
        val santosGen2 = santosBox.rowSpans.first { it.genRow == carmellaNode.genRow }
        assertTrue("Unmarried Carmella stays strictly OUTSIDE Cremen box", carmellaNode.colSlot > cremenGen2.maxColSlot + 0.1f)
        assertTrue("Unmarried Leon stays strictly OUTSIDE Santos box", leonNode.colSlot < santosGen2.minColSlot - 0.1f)

        // Shared biological child Louiss STILL exists in BOTH boxes!
        val cremenGen3 = cremenBox.rowSpans.first { it.genRow == louissNode.genRow }
        val santosGen3 = santosBox.rowSpans.first { it.genRow == louissNode.genRow }
        assertTrue("Shared bio child Louiss sits inside Cremen box", louissNode.colSlot in cremenGen3.minColSlot..cremenGen3.maxColSlot)
        assertTrue("Shared bio child Louiss sits inside Santos box", louissNode.colSlot in santosGen3.minColSlot..santosGen3.maxColSlot)
    }

    @Test
    fun guard5_cleanRectangleClanBox_keepsGen1SiblingBusInsideAndRemovesGen4StaircaseNotch() {
        // Reproduces Cremen Clan with 4 generations (Gen 1 founders -> 3 Gen 2 siblings including Leon -> Gen 3 -> narrower Gen 4)
        // married to Carmella (Santos Clan folded) who has Santos-only adoptive child Francis.
        val arturo = Person(id = "c_art", firstName = "Arturo", lastName = "Cremen", gender = "Male", birthDate = "1950-01-01", spouseId = "c_lou")
        val lourdes = Person(id = "c_lou", firstName = "Lourdes", lastName = "Cremen", gender = "Female", birthDate = "1952-01-01", spouseId = "c_art")
        val ferd = Person(id = "c_ferd", firstName = "Ferdinand", lastName = "Cremen", gender = "Male", birthDate = "1974-01-01", fatherId = "c_art", motherId = "c_lou")
        val agustin = Person(id = "c_agu", firstName = "Agustin", lastName = "Cremen", gender = "Male", birthDate = "1978-01-01", fatherId = "c_art", motherId = "c_lou")
        val leon = Person(id = "c_leon", firstName = "Leon", lastName = "Cremen", gender = "Male", birthDate = "1995-01-12", fatherId = "c_art", motherId = "c_lou", spouseId = "s_carmella", marriageDate = "2016-05-20")

        val marco = Person(id = "c_marco", firstName = "Marco", lastName = "Cremen", gender = "Male", birthDate = "1998-01-01", fatherId = "c_ferd")
        val nico = Person(id = "c_nico", firstName = "Nico", lastName = "Cremen", gender = "Male", birthDate = "2020-01-01", fatherId = "c_marco")

        val juan = Person(id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952-03-01", spouseId = "s_maria")
        val maria = Person(id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1954-05-05", spouseId = "s_juan")
        val carmella = Person(id = "s_carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1998-06-10", fatherId = "s_juan", motherId = "s_maria", spouseId = "c_leon", marriageDate = "2016-05-20")

        val louiss = Person(id = "b_louiss", firstName = "Louiss", lastName = "Cremen", gender = "Male", birthDate = "2018-02-14", fatherId = "c_leon", motherId = "s_carmella")
        val francis = Person(id = "b_francis", firstName = "Francis", lastName = "Santos", gender = "Male", birthDate = "2018-08-01", adoptiveMotherId = "s_carmella")

        val persons = listOf(arturo, lourdes, ferd, agustin, leon, marco, nico, juan, maria, carmella, louiss, francis)
        val bridgeIds = setOf("c_leon", "s_carmella")
        val homeFolded = TreeGridLayoutEngine.computeInitialFoldedHomeClans(persons, focalPersonId = "s_carmella", mergedBridgePersonIds = bridgeIds)

        val foldedInit = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = "s_carmella",
            foldedHomeClanKeys = homeFolded,
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        val cremenPill = foldedInit.nodeByPersonId["c_leon"]!!.clanPill!!
        val cremenKey = cremenPill.clanKey

        // Open ONLY Cremen Clan (Santos stays folded — exact scenario from Close-up #1 & #2)
        val cremenOnlyOpen = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            unfoldedClanKeys = if (cremenPill.isHomeClan) emptySet() else setOf(cremenKey),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = "s_carmella",
            foldedHomeClanKeys = if (cremenPill.isHomeClan) emptySet() else homeFolded,
            fullExpandedClanKeys = setOf(cremenKey),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )

        val cremenBox = cremenOnlyOpen.clanBoxes.first { it.clanKey == cremenKey }
        val arturoNode = cremenOnlyOpen.nodeByPersonId["c_art"]!!
        val leonNode = cremenOnlyOpen.nodeByPersonId["c_leon"]!!
        val francisNode = cremenOnlyOpen.nodeByPersonId["b_francis"]!!
        val nicoNode = cremenOnlyOpen.nodeByPersonId["c_nico"]!!

        // 1. Gen 1 right edge must extend at least to Leon's colSlot so Gen 1 -> Gen 2 sibling bus NEVER floats outside!
        val gen1Span = cremenBox.rowSpans.first { it.genRow == arturoNode.genRow }
        assertTrue(
            "Gen 1 Cremen box (${gen1Span.maxColSlot}) must cover Leon (${leonNode.colSlot}) so Gen 1->2 sibling bus stays inside!",
            gen1Span.maxColSlot >= leonNode.colSlot - 0.01f
        )

        // 2. Gen 4 right edge must stay flush with Cremen's own maxColSlot (no jagged inward staircase notch!)
        val gen4Span = cremenBox.rowSpans.first { it.genRow == nicoNode.genRow }
        assertTrue(
            "Gen 4 Cremen box (${gen4Span.maxColSlot}) must stay flush with Leon (${leonNode.colSlot}) instead of notching inward!",
            gen4Span.maxColSlot >= leonNode.colSlot - 0.01f
        )

        // 3. Anti-Swallow Guard: Gen 3 must NOT swallow Santos-only adoptive child Francis!
        val gen3Span = cremenBox.rowSpans.first { it.genRow == francisNode.genRow }
        assertTrue(
            "Gen 3 Cremen box (${gen3Span.maxColSlot}) must NOT swallow Santos-only Francis (${francisNode.colSlot})!",
            gen3Span.maxColSlot < francisNode.colSlot - 0.1f
        )
    }
}
