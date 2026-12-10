package com.example.btproject2

import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.FanChartLayoutEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.engine.RelativeAdoptionRuleEngine
import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.engine.TreeOrthogonalLineRouter
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end verification suite for Adaptive Direction D Cross-Generation Bloodline Placement
 * across GenerationHierarchyEngine, KinshipTitleHelper, RelativeAdoptionRuleEngine,
 * TreeGridLayoutEngine, TreeOrthogonalLineRouter, GenerationBloodlineExplorerEngine,
 * and FanChartLayoutEngine.
 */
class CrossGenInLawDirectionDTest {

    private fun assertZeroCardOverlaps(layout: TreeGridLayoutEngine.GridLayoutResult) {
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

    /**
     * Runs KinTrace's full 6-stage orthogonal line router (biological buses + cross-gen gold ♥ marriage
     * corridors + RA 11642 adoptive tracks + Stage 5 overpass cutouts + Stage 6 inspector) on a layout
     * and asserts ZERO overlaps, ZERO card/name hits, ZERO pill hits, and ZERO uncovered crossings.
     */
    private fun assertRouterZeroOverlapInvariants(
        layout: TreeGridLayoutEngine.GridLayoutResult,
        persons: List<Person>
    ) {
        val dp = 1f
        val slotPitchX = 148f * dp
        val baseRowPitchY = 176f * dp
        val margin = 90f * dp
        val medR = 26f * dp
        val cardW = 104f * dp
        val byId = persons.associateBy { it.id }

        val colXById = layout.nodes.associate { it.person.id to (margin + it.colSlot * slotPitchX) }
        val channelTracks = mutableMapOf<Int, MutableList<TreeOrthogonalLineRouter.CorridorTrackRequest>>()

        layout.unions.forEach { u ->
            if (u.isFolded || u.childIds.isEmpty()) return@forEach
            val lX = colXById[u.leftPersonId] ?: return@forEach
            val rX = if (u.rightPersonId != u.leftPersonId) colXById[u.rightPersonId] else null
            val dropX = if (rX != null) (lX + rX) / 2f else lX
            val kidXs = u.childIds.mapNotNull { colXById[it] }
            if (kidXs.isEmpty()) return@forEach
            val lo = minOf(dropX, kidXs.minOrNull()!!)
            val hi = maxOf(dropX, kidXs.maxOrNull()!!)
            if (hi - lo > 4f) {
                val ch = u.genRow + 1
                channelTracks.getOrPut(ch) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "bus:${u.unionKey}",
                        corridorKey = ch,
                        minX = lo,
                        maxX = hi,
                        laneHeightPx = TreeOrthogonalLineRouter.BIO_LANE_GAP_DP * dp,
                        priority = 0,
                        topPins = listOf(dropX),
                        bottomPins = kidXs,
                        weight = 20
                    )
                )
            }
        }

        val cgmReqsPre = layout.crossGenMarriages.filter { it.useDirectCorridor }.mapNotNull { cgm ->
            val uX = colXById[cgm.upperSpouseId] ?: return@mapNotNull null
            val lX = colXById[cgm.lowerSpouseId] ?: return@mapNotNull null
            val lowerName = byId[cgm.lowerSpouseId]?.firstName ?: "Spouse"
            val label = "♥ Married to $lowerName (G${cgm.lowerGenRow + 1})"
            TreeOrthogonalLineRouter.CrossGenMarriageRouteRequest(
                id = "cgm:${cgm.pairKey}",
                upperSpouseId = cgm.upperSpouseId,
                lowerSpouseId = cgm.lowerSpouseId,
                upperGenRow = cgm.upperGenRow,
                lowerGenRow = cgm.lowerGenRow,
                upperX = uX,
                upperCenterY = 0f,
                upperBottomStartY = 0f,
                lowerX = lX,
                lowerCenterY = 0f,
                lowerBottomStartY = 0f,
                sharedChildTargets = cgm.sharedChildIds.mapNotNull { cid ->
                    colXById[cid]?.let { cid to TreeOrthogonalLineRouter.Point2D(it, 0f) }
                },
                pillLabel = label,
                pillWidthPx = maxOf(108f, label.length * 6.2f + 16f),
                marriageStatus = cgm.marriageStatus,
                isLegallyMarried = cgm.isLegallyMarried
            )
        }
        TreeOrthogonalLineRouter.buildCrossGenMarriageChannelTrackRequests(cgmReqsPre, medR, dp).forEach { req ->
            channelTracks.getOrPut(req.corridorKey) { mutableListOf() }.add(req)
        }

        val channelPlans = channelTracks.mapValues { (_, list) ->
            TreeOrthogonalLineRouter.scheduleCorridorLanes(list, dp)
        }
        val reqHByCh = channelPlans.mapValues { (_, plan) -> plan.totalRequiredHeightPx + 14f * dp }
        val rowLayout = TreeOrthogonalLineRouter.computeUnifiedRowLayout(
            maxGenRow = layout.maxGenRow,
            marginTopPx = margin,
            baseRowPitchPx = baseRowPitchY,
            medallionRadiusPx = medR,
            maxTopOverhangByGen = emptyMap(),
            maxBottomDepthByGen = emptyMap(),
            channelRequiredHeightByIdx = reqHByCh,
            dp = dp
        )

        fun channelY(ch: Int, trackId: String): Float {
            val chTop = rowLayout.channelTop(ch)
            val off = channelPlans[ch]?.laneCenterOffsetYByTrackId?.get(trackId)
            return if (off != null) chTop + 7f * dp + off else (chTop + rowLayout.channelBottom(ch)) / 2f
        }

        val obstacles = layout.nodes.map { n ->
            val x = colXById.getValue(n.person.id)
            val nodeY = rowLayout.nodeY(n.genRow)
            val cy = nodeY - 18f * dp
            TreeOrthogonalLineRouter.ObstacleBox(
                id = n.person.id,
                left = x - cardW * 0.44f,
                top = cy - medR - 8f * dp,
                right = x + cardW * 0.44f,
                bottom = cy + medR + 34f * dp,
                nameLeft = x - 34f * dp,
                nameTop = cy + medR + 2f * dp,
                nameRight = x + 34f * dp,
                nameBottom = cy + medR + 32f * dp
            )
        } + layout.linkedReferenceNodes.map { lr ->
            val x = margin + lr.colSlot * slotPitchX
            val nodeY = rowLayout.nodeY(lr.genRow)
            val cy = nodeY - 18f * dp
            TreeOrthogonalLineRouter.ObstacleBox(
                id = lr.refId,
                left = x - cardW * 0.44f,
                top = cy - medR - 22f * dp,
                right = x + cardW * 0.44f,
                bottom = cy + medR + 34f * dp,
                nameLeft = x - 34f * dp,
                nameTop = cy + medR + 2f * dp,
                nameRight = x + 34f * dp,
                nameBottom = cy + medR + 32f * dp
            )
        }

        val allH = mutableListOf<TreeOrthogonalLineRouter.HSegment>()
        val allV = mutableListOf<TreeOrthogonalLineRouter.VSegment>()
        val allPolys = mutableListOf<Pair<String, List<TreeOrthogonalLineRouter.Point2D>>>()
        val allPills = mutableListOf<TreeOrthogonalLineRouter.PillBox>()

        val directHandledKids = layout.crossGenMarriages
            .filter { it.useDirectCorridor }
            .flatMap { it.sharedChildIds }
            .toSet()

        layout.unions.forEach { u ->
            if (u.isFolded || u.childIds.isEmpty()) return@forEach
            val lX = colXById[u.leftPersonId] ?: return@forEach
            val rX = if (u.rightPersonId != u.leftPersonId) colXById[u.rightPersonId] else null
            val kids = u.childIds.filter { cid -> rX != null || cid !in directHandledKids }
            if (kids.isEmpty()) return@forEach
            val dropX = if (rX != null) (lX + rX) / 2f else lX
            val parentCy = rowLayout.nodeY(u.genRow) - 18f * dp
            val dropStartY = if (rX != null) parentCy + 9f * dp else parentCy + medR + 36f * dp
            val yBus = channelY(u.genRow + 1, "bus:${u.unionKey}")
            val excl = setOf(u.leftPersonId, u.rightPersonId) + kids
            allV.add(TreeOrthogonalLineRouter.VSegment("bus:${u.unionKey}", "bus:${u.unionKey}", dropX, dropStartY, yBus, excl))
            val kidXs = kids.mapNotNull { colXById[it] }
            val busL = minOf(dropX, kidXs.minOrNull()!!)
            val busR = maxOf(dropX, kidXs.maxOrNull()!!)
            if (busR - busL > 1f) {
                allH.add(TreeOrthogonalLineRouter.HSegment("bus:${u.unionKey}", "bus:${u.unionKey}", busL, busR, yBus, false, excl))
            }
            kids.forEach { cid ->
                val cx = colXById[cid] ?: return@forEach
                val cRow = layout.nodeByPersonId[cid]?.genRow ?: (u.genRow + 1)
                val cTop = (rowLayout.nodeY(cRow) - 18f * dp) - medR - 4f * dp
                allV.add(TreeOrthogonalLineRouter.VSegment("bus:${u.unionKey}", "bus:${u.unionKey}", cx, yBus, cTop, excl))
            }
        }

        val cgmReqsFinal = layout.crossGenMarriages.filter { it.useDirectCorridor }.mapNotNull { cgm ->
            val uX = colXById[cgm.upperSpouseId] ?: return@mapNotNull null
            val lX = colXById[cgm.lowerSpouseId] ?: return@mapNotNull null
            val uCy = rowLayout.nodeY(cgm.upperGenRow) - 18f * dp
            val lCy = rowLayout.nodeY(cgm.lowerGenRow) - 18f * dp
            val lowerName = byId[cgm.lowerSpouseId]?.firstName ?: "Spouse"
            val label = "♥ Married to $lowerName (G${cgm.lowerGenRow + 1})"
            val hasUnmOnLeft = layout.unmarriedCoParentUnions.any {
                it.rightParentId == cgm.upperSpouseId
            }
            TreeOrthogonalLineRouter.CrossGenMarriageRouteRequest(
                id = "cgm:${cgm.pairKey}",
                upperSpouseId = cgm.upperSpouseId,
                lowerSpouseId = cgm.lowerSpouseId,
                upperGenRow = cgm.upperGenRow,
                lowerGenRow = cgm.lowerGenRow,
                upperX = uX,
                upperCenterY = uCy,
                upperBottomStartY = uCy + medR + 36f * dp,
                lowerX = lX,
                lowerCenterY = lCy,
                lowerBottomStartY = lCy + medR + 36f * dp,
                sharedChildTargets = cgm.sharedChildIds.mapNotNull { cid ->
                    val cx = colXById[cid] ?: return@mapNotNull null
                    val cRow = layout.nodeByPersonId[cid]?.genRow ?: (cgm.lowerGenRow + 1)
                    val cTop = (rowLayout.nodeY(cRow) - 18f * dp) - medR - 4f * dp
                    cid to TreeOrthogonalLineRouter.Point2D(cx, cTop)
                },
                pillLabel = label,
                pillWidthPx = maxOf(108f, label.length * 6.2f + 16f),
                marriageStatus = cgm.marriageStatus,
                isLegallyMarried = cgm.isLegallyMarried,
                upperLeftMidBlocked = hasUnmOnLeft
            )
        }

        val routedCgms = TreeOrthogonalLineRouter.routeCrossGenMarriageConnectorsUnified(
            requests = cgmReqsFinal,
            rowLayout = rowLayout,
            channelTrackYResolver = { ch, id -> channelY(ch, id) },
            obstacles = obstacles,
            existingHoriz = allH,
            existingVerts = allV,
            existingPills = allPills,
            medallionRadiusPx = medR,
            dp = dp
        )
        routedCgms.forEach { routed ->
            allPolys.add(routed.request.id to routed.marriagePoints)
            allH.addAll(routed.horizontalSegments)
            allV.addAll(routed.verticalSegments)
            val pw = routed.request.pillWidthPx
            allPills.add(
                TreeOrthogonalLineRouter.PillBox(
                    groupKey = routed.request.id,
                    left = routed.pillCenterX - pw / 2f,
                    top = routed.pillCenterY - 9f * dp,
                    right = routed.pillCenterX + pw / 2f,
                    bottom = routed.pillCenterY + 9f * dp
                )
            )
        }

        val gaps = TreeOrthogonalLineRouter.detectUnrelatedCrossings(allH, allV, dp)
        val report = TreeOrthogonalLineRouter.verifyZeroOverlapInvariants(
            polylines = allPolys,
            horizontalSegments = allH,
            verticalSegments = allV,
            obstacles = obstacles,
            pillBoxes = allPills,
            crossingGaps = gaps,
            dp = dp
        )
        assertTrue(
            "Stage-6 zero-overlap audit failed: nonOrtho=${report.nonOrthogonalSegments}, " +
                "hOver=${report.horizontalOverlaps}, vOver=${report.verticalOverlaps}, " +
                "cardHits=${report.cardOrNameHits}, pillHits=${report.pillHits}, missingGaps=${report.uncoveredCrossings}",
            report.isClean
        )
    }

    // ── Scenario 1: G1 + G2 Married In-Law (`Juan × Clara → Laon` + `Pedro ♥ Clara → Ana`) ──
    @Test
    fun scenario1_g1PlusG2InLaw_claraAnchorsOnGen1_laonOnGen2_compoundKinship_zeroClones() {
        val juan = Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1955", spouseId = "maria")
        val maria = Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1958", spouseId = "juan")
        val pedro = Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1982", fatherId = "juan", motherId = "maria", spouseId = "clara")
        val clara = Person(id = "clara", firstName = "Clara", lastName = "Reyes", gender = "Female", birthDate = "1985", spouseId = "pedro")
        val laon = Person(id = "laon", firstName = "Laon", lastName = "Santos", gender = "Male", birthDate = "2006", fatherId = "juan", motherId = "clara", isVerifiedConsanguineousBirth = true)
        val ana = Person(id = "ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "2008", fatherId = "pedro", motherId = "clara")

        val persons = listOf(juan, maria, pedro, clara, laon, ana)
        val gen1 = GenerationHierarchyEngine.computeGenerations1Based(persons)

        assertEquals("Juan stays Gen 1", 1, gen1["juan"])
        assertEquals("Maria stays Gen 1", 1, gen1["maria"])
        assertEquals("Clara lifts side-by-side to Gen 1 under Direction D", 1, gen1["clara"])
        assertEquals("Pedro stays Gen 2", 2, gen1["pedro"])
        assertEquals("Laon sits on exact same bloodline row as Pedro (Gen 2)", 2, gen1["laon"])
        assertEquals("Ana sits strictly below both Pedro & Clara (Gen 3)", 3, gen1["ana"])
        assertTrue("validateHierarchy must pass for every parent-child pair", GenerationHierarchyEngine.validateHierarchy(persons, gen1))

        val eraLabels = GenerationHierarchyEngine.computeGenerationEraLabels(persons, gen1)
        assertEquals("Lifted Clara (1985) must NOT skew Gen 1 era label away from 1950s", "1950s", eraLabels[1])

        // Global Compound Kinship (never hide blood behind step titles!)
        // Note: resolveTitle(target, focal, allMembers) returns what `target` is to `focal`.
        assertEquals("HALF-BROTHER · STEPSON", KinshipTitleHelper.resolveTitle(laon, pedro, persons))
        assertEquals("HALF-BROTHER · STEPFATHER", KinshipTitleHelper.resolveTitle(pedro, laon, persons))

        // Layout: compact unobstructed tree -> direct 90° Gold ♥ corridor, ZERO clones, prohibited ══(!)══ bar!
        val layout = TreeGridLayoutEngine.computeLayout(persons, focalPersonId = "pedro")
        assertZeroCardOverlaps(layout)
        assertTrue("Small demo must have ZERO Linked Reference Clones", layout.linkedReferenceNodes.isEmpty())
        assertEquals("Clara and Juan must sit on GenRow 0", 0, layout.nodeByPersonId["clara"]!!.genRow)
        assertEquals("Laon and Pedro must sit on GenRow 1", 1, layout.nodeByPersonId["laon"]!!.genRow)
        assertEquals(1, layout.nodeByPersonId["pedro"]!!.genRow)
        assertEquals(2, layout.nodeByPersonId["ana"]!!.genRow)

        val cgm = layout.crossGenMarriages.firstOrNull { it.upperSpouseId == "clara" && it.lowerSpouseId == "pedro" }
        assertNotNull("Must emit CrossGenMarriageSpec(clara, pedro)", cgm)
        assertTrue("Compact demo must use direct 90° Gold ♥ corridor", cgm!!.useDirectCorridor)
        assertNull("Direct corridor mode has no partner ref clone", cgm.partnerRefId)
        assertEquals(listOf("ana"), cgm.sharedChildIds)

        val unmBridge = layout.unmarriedCoParentUnions.firstOrNull {
            setOf(it.fatherId, it.motherId) == setOf("juan", "clara")
        }
        assertNotNull("Juan & Clara must bridge side-by-side on Gen 1", unmBridge)
        assertTrue("Juan & Clara side-by-side union must render NSGC red ══(!)══ bar", unmBridge!!.isProhibitedConsanguineous)

        // Bloodline Trace for Pedro includes Laon on Gen 2!
        val pedroTrace = GenerationBloodlineExplorerEngine.buildState(
            persons = persons,
            anchorId = "pedro",
            requestedDirection = GenerationBloodlineExplorerEngine.TraceDirection.ASCENDANTS,
            requestedGenDepth = 2
        )!!
        val laonTraceNode = pedroTrace.nodes.firstOrNull { it.person.id == "laon" }
        assertNotNull("Pedro's Bloodline Trace must include Laon", laonTraceNode)
        assertEquals("Laon must sit on Gen 2 in Bloodline Trace", 2, laonTraceNode!!.treeGen)

        // Stage-6 Orthogonal Zero-Overlap Router Audit
        assertRouterZeroOverlapInvariants(layout, persons)
    }

    // ── Scenario 2: G1 + G3 Married In-Law (`Juan × Liza → Marco` + `Carlo ♥ Liza → Nico`) ──
    @Test
    fun scenario2_g1PlusG3InLaw_lizaAnchorsOnGen1_marcoOnGen2_compoundKinship_zeroClones() {
        val juan = Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1950", spouseId = "maria")
        val maria = Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1953", spouseId = "juan")
        val pedro = Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1976", fatherId = "juan", motherId = "maria", spouseId = "elena")
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1978", spouseId = "pedro")
        val carlo = Person(id = "carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2002", fatherId = "pedro", motherId = "elena", spouseId = "liza")
        val liza = Person(id = "liza", firstName = "Liza", lastName = "Diaz", gender = "Female", birthDate = "2005", spouseId = "carlo")
        val marco = Person(id = "marco", firstName = "Marco", lastName = "Santos", gender = "Male", birthDate = "2024", fatherId = "juan", motherId = "liza", isVerifiedConsanguineousBirth = true)
        val nico = Person(id = "nico", firstName = "Nico", lastName = "Santos", gender = "Male", birthDate = "2025", fatherId = "carlo", motherId = "liza")

        val persons = listOf(juan, maria, pedro, elena, carlo, liza, marco, nico)
        val gen1 = GenerationHierarchyEngine.computeGenerations1Based(persons)

        assertEquals(1, gen1["liza"])
        assertEquals(2, gen1["marco"])
        assertEquals(2, gen1["pedro"])
        assertEquals(3, gen1["carlo"])
        assertEquals(4, gen1["nico"])
        assertTrue(GenerationHierarchyEngine.validateHierarchy(persons, gen1))

        val eraLabels = GenerationHierarchyEngine.computeGenerationEraLabels(persons, gen1)
        assertEquals("Liza (2005) on Gen 1 must NOT shift Gen 1 era away from 1950s", "1950s", eraLabels[1])

        assertEquals("HALF-UNCLE · STEPSON", KinshipTitleHelper.resolveTitle(marco, carlo, persons))
        assertEquals("HALF-NEPHEW · STEPFATHER", KinshipTitleHelper.resolveTitle(carlo, marco, persons))
        assertEquals("HALF-BROTHER · STEP-GRANDSON", KinshipTitleHelper.resolveTitle(marco, pedro, persons))

        val layout = TreeGridLayoutEngine.computeLayout(persons, focalPersonId = "carlo")
        assertZeroCardOverlaps(layout)
        assertTrue("Compact G1+G3 tree must have ZERO clones", layout.linkedReferenceNodes.isEmpty())
        val cgm = layout.crossGenMarriages.firstOrNull { it.upperSpouseId == "liza" && it.lowerSpouseId == "carlo" }
        assertNotNull(cgm)
        assertTrue(cgm!!.useDirectCorridor)
        assertRouterZeroOverlapInvariants(layout, persons)
    }

    // ── Scenario 3: Reinforcement 5 (`+ Add Parents` Reyes Sr. ♥ Reyes Sra. ABOVE Clara — ZERO Juan Clones!) ──
    @Test
    fun scenario3_outsideInLawParentsPrependAboveClara_zeroJuanClones() {
        val reyesSr = Person(id = "reyes_sr", firstName = "Reyes Sr.", lastName = "Reyes", gender = "Male", birthDate = "1956", spouseId = "reyes_sra")
        val reyesSra = Person(id = "reyes_sra", firstName = "Reyes Sra.", lastName = "Reyes", gender = "Female", birthDate = "1959", spouseId = "reyes_sr")
        val juan = Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1955", spouseId = "maria")
        val maria = Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1958", spouseId = "juan")
        val pedro = Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1982", fatherId = "juan", motherId = "maria", spouseId = "clara")
        val clara = Person(id = "clara", firstName = "Clara", lastName = "Reyes", gender = "Female", birthDate = "1985", fatherId = "reyes_sr", motherId = "reyes_sra", spouseId = "pedro")
        val laon = Person(id = "laon", firstName = "Laon", lastName = "Santos", gender = "Male", birthDate = "2006", fatherId = "juan", motherId = "clara", isVerifiedConsanguineousBirth = true)
        val ana = Person(id = "ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "2008", fatherId = "pedro", motherId = "clara")

        val persons = listOf(reyesSr, reyesSra, juan, maria, pedro, clara, laon, ana)
        val gen1 = GenerationHierarchyEngine.computeGenerations1Based(persons)

        assertEquals("Reyes Sr. prepends cleanly to Gen 1 above Clara", 1, gen1["reyes_sr"])
        assertEquals("Reyes Sra. prepends cleanly to Gen 1 above Clara", 1, gen1["reyes_sra"])
        assertEquals("Maria sits on Gen 2", 2, gen1["maria"])
        assertEquals("Juan sits on Gen 2", 2, gen1["juan"])
        assertEquals("Clara stays side-by-side with Juan on Gen 2 (NEVER drops to Pedro!)", 2, gen1["clara"])
        assertEquals("Pedro sits on Gen 3", 3, gen1["pedro"])
        assertEquals("Laon sits on exact same row as Pedro (Gen 3)", 3, gen1["laon"])
        assertEquals("Ana sits on Gen 4", 4, gen1["ana"])
        assertTrue(GenerationHierarchyEngine.validateHierarchy(persons, gen1))

        // Test BOTH focal=pedro AND focal=null on a personal tree (autoCollapseUnclaimedInLaws = false,
        // matching InteractiveTreeActivity) to guarantee Reyes prepends cleanly to Row 0 above Clara with ZERO Juan clones!
        listOf("pedro", null).forEach { focal ->
            val layout = TreeGridLayoutEngine.computeLayout(
                persons = persons,
                autoCollapseUnclaimedInLaws = false,
                focalPersonId = focal
            )
            assertZeroCardOverlaps(layout)
            assertTrue(
                "Adding Reyes Sr. & Sra. above Clara must create ZERO Juan clones (focal=$focal), refs=${layout.linkedReferenceNodes}",
                layout.linkedReferenceNodes.none { it.originPersonId == "juan" }
            )
            assertEquals("Reyes Sr. on row 0 (focal=$focal)", 0, layout.nodeByPersonId["reyes_sr"]!!.genRow)
            assertEquals("Juan & Clara share row 1 (focal=$focal)", 1, layout.nodeByPersonId["juan"]!!.genRow)
            assertEquals("Clara shares row 1 (focal=$focal)", 1, layout.nodeByPersonId["clara"]!!.genRow)
            assertEquals("Pedro & Laon share row 2 (focal=$focal)", 2, layout.nodeByPersonId["pedro"]!!.genRow)
            assertEquals("Laon shares row 2 (focal=$focal)", 2, layout.nodeByPersonId["laon"]!!.genRow)
            assertEquals("Ana sits on row 3 (focal=$focal)", 3, layout.nodeByPersonId["ana"]!!.genRow)
            assertRouterZeroOverlapInvariants(layout, persons)
        }

        // Also verify Merged Clan Space mode (autoCollapseUnclaimedInLaws = true): Reyes folds onto Clara's pill
        // with ZERO Juan clones and unfolds cleanly to Row 0 above Clara!
        val mergedFolded = TreeGridLayoutEngine.computeLayout(persons, autoCollapseUnclaimedInLaws = true, focalPersonId = "pedro")
        assertTrue("Merged folded mode must also spawn ZERO Juan clones", mergedFolded.linkedReferenceNodes.none { it.originPersonId == "juan" })
        val reyesClanKey = mergedFolded.clanKeysByBridgePerson["clara"]
        assertNotNull("Merged mode must attach foldable Reyes clan pill to Clara", reyesClanKey)
        val mergedUnfolded = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            unfoldedClanKeys = setOf(reyesClanKey!!),
            autoCollapseUnclaimedInLaws = true,
            focalPersonId = "pedro"
        )
        assertZeroCardOverlaps(mergedUnfolded)
        assertEquals("Unfolded Reyes Sr. prepends to Row 0 above Clara", 0, mergedUnfolded.nodeByPersonId["reyes_sr"]!!.genRow)
        assertTrue("Merged unfolded mode must spawn ZERO Juan clones", mergedUnfolded.linkedReferenceNodes.none { it.originPersonId == "juan" })
    }

    // ── Scenario 4: True Lineal Blood Descendant (`Juan` Gen 1 + Biological Granddaughter `Ana` Gen 3 → `Miguel` Gen 4) ──
    @Test
    fun scenario4_linealBloodDescendant_anaStaysGen3_miguelGen4_traceAndFanChartAligned() {
        val juan = Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1950", spouseId = "maria")
        val maria = Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1953", spouseId = "juan")
        val pedro = Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1976", fatherId = "juan", motherId = "maria", spouseId = "elena")
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1978", spouseId = "pedro")
        val ana = Person(id = "ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "2002", fatherId = "pedro", motherId = "elena")
        val miguel = Person(id = "miguel", firstName = "Miguel", lastName = "Santos", gender = "Male", birthDate = "2024", fatherId = "juan", motherId = "ana", isVerifiedConsanguineousBirth = true)

        val persons = listOf(juan, maria, pedro, elena, ana, miguel)
        val gen1 = GenerationHierarchyEngine.computeGenerations1Based(persons)

        assertEquals("Juan stays Gen 1", 1, gen1["juan"])
        assertEquals("Pedro stays Gen 2", 2, gen1["pedro"])
        assertEquals("Biological granddaughter Ana MUST stay below Pedro on Gen 3", 3, gen1["ana"])
        assertEquals("Miguel sits safely on Gen 4 below Ana", 4, gen1["miguel"])
        assertTrue(GenerationHierarchyEngine.validateHierarchy(persons, gen1))

        assertEquals("HALF-BROTHER · GRANDSON", KinshipTitleHelper.resolveTitle(miguel, pedro, persons))
        assertEquals("SON · GREAT-GRANDSON", KinshipTitleHelper.resolveTitle(miguel, juan, persons))

        // Compact tree -> direct 90° NSGC long-span corridor (zero clones!)
        val layout = TreeGridLayoutEngine.computeLayout(persons, focalPersonId = "pedro")
        assertZeroCardOverlaps(layout)
        val cu = layout.consanguineousUnions.firstOrNull { it.childId == "miguel" }
        assertNotNull(cu)
        assertTrue("Compact lineal tree uses direct 90° NSGC long-span corridor", cu!!.useDirectLongSpanCorridor)

        // Pedro Bloodline Trace (ASCENDANTS depth=2) MUST NOT hide Miguel (Gen 4 > anchorGen 2)!
        val pedroTrace = GenerationBloodlineExplorerEngine.buildState(
            persons = persons,
            anchorId = "pedro",
            requestedDirection = GenerationBloodlineExplorerEngine.TraceDirection.ASCENDANTS,
            requestedGenDepth = 2
        )!!
        assertTrue(
            "Pedro's Bloodline Trace must include pedigree-collapse half-brother Miguel",
            pedroTrace.nodes.any { it.person.id == "miguel" }
        )

        // Fan Chart (BOTH ALL_CLAN and BRANCH_DESCENDANTS) anchors Miguel under deeper parent Ana (Ring 3), NOT Ring 1 beside Pedro!
        val fanAll = FanChartLayoutEngine.computeLayout(persons, mode = FanChartLayoutEngine.FanMode.ALL_CLAN, focalPersonId = "juan")
        val pedroRingAll = fanAll.slices.first { it.person?.id == "pedro" }.ringIndex
        val anaRingAll = fanAll.slices.first { it.person?.id == "ana" }.ringIndex
        val miguelRingAll = fanAll.slices.first { it.person?.id == "miguel" }.ringIndex
        assertTrue(
            "In FanChart ALL_CLAN, Miguel (ring=$miguelRingAll) must sit strictly outside Ana (ring=$anaRingAll > Pedro=$pedroRingAll)",
            miguelRingAll > anaRingAll && anaRingAll > pedroRingAll
        )

        val fanDesc = FanChartLayoutEngine.computeLayout(persons, mode = FanChartLayoutEngine.FanMode.BRANCH_DESCENDANTS, focalPersonId = "juan")
        val pedroRingDesc = fanDesc.slices.first { it.person?.id == "pedro" }.ringIndex
        val anaRingDesc = fanDesc.slices.first { it.person?.id == "ana" }.ringIndex
        val miguelRingDesc = fanDesc.slices.first { it.person?.id == "miguel" }.ringIndex
        assertTrue(
            "In FanChart BRANCH_DESCENDANTS, Miguel (ring=$miguelRingDesc) must anchor under Ana (ring=$anaRingDesc), NOT beside Pedro ($pedroRingDesc)",
            miguelRingDesc > anaRingDesc && anaRingDesc > pedroRingDesc
        )
    }

    // ── Scenario 5: RA 11642 Sibling Adoption (`Pedro` adopts `Laon` -> stays Gen 2 + BIO HALF-BROTHER title!) ──
    @Test
    fun scenario5_ra11642PedroAdoptsLaon_staysGen2_andShowsBioHalfBrother() {
        val juan = Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1955", spouseId = "maria")
        val maria = Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1958", spouseId = "juan")
        val pedro = Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1982", fatherId = "juan", motherId = "maria", spouseId = "clara")
        val clara = Person(id = "clara", firstName = "Clara", lastName = "Reyes", gender = "Female", birthDate = "1985", spouseId = "pedro")
        val laon = Person(
            id = "laon", firstName = "Laon", lastName = "Santos", gender = "Male", birthDate = "2006",
            fatherId = "juan", motherId = "clara",
            adoptiveFatherId = "pedro",
            isVerifiedConsanguineousBirth = true
        )

        val persons = listOf(juan, maria, pedro, clara, laon)
        val gen1 = GenerationHierarchyEngine.computeGenerations1Based(persons)
        assertEquals("Laon stays on biological Gen 2 even after Pedro legally adopts him", 2, gen1["laon"])
        assertEquals(2, gen1["pedro"])

        val bioTie = RelativeAdoptionRuleEngine.classifyBiologicalTie(pedro, laon, persons)
        assertEquals("Biological Half-Brother", bioTie.adopterRoleLabel)
        assertEquals("Biological Half-Brother", bioTie.childRoleLabel)

        assertEquals("ADOPTIVE SON · BIO HALF-BROTHER", KinshipTitleHelper.resolveTitle(laon, pedro, persons))
        assertEquals("ADOPTIVE FATHER · BIO HALF-BROTHER", KinshipTitleHelper.resolveTitle(pedro, laon, persons))
    }

    // ── Scenario 6: Real 22-Person 4-Generation Scale & Dynamic Mutation Stress Tests ──
    @Test
    fun scenario6_real22PersonTree_autoSwitchesToPartnerRefChip_andSurvivesMutationsZeroOverlap() {
        fun build22PersonBase(): MutableList<Person> = mutableListOf(
            // Gen 1: AO ♥ CO
            Person(id = "ao", firstName = "AO", lastName = "Ojeda", gender = "Male", birthDate = "1952", spouseId = "co"),
            Person(id = "co", firstName = "CO", lastName = "Ojeda", gender = "Female", birthDate = "1955", spouseId = "ao"),
            // Gen 2: 3 branches — Son 1 ♥ Wife 1, Son 2 ♥ Wife 2 (interior!), Son 3 ♥ Wife 3
            Person(id = "s1", firstName = "Son1", lastName = "Ojeda", gender = "Male", birthDate = "1976", fatherId = "ao", motherId = "co", spouseId = "w1"),
            Person(id = "w1", firstName = "Wife1", lastName = "Cruz", gender = "Female", birthDate = "1978", spouseId = "s1"),
            Person(id = "s2", firstName = "Son2", lastName = "Ojeda", gender = "Male", birthDate = "1979", fatherId = "ao", motherId = "co", spouseId = "w2"),
            Person(id = "w2", firstName = "Wife2", lastName = "Reyes", gender = "Female", birthDate = "1981", spouseId = "s2"),
            Person(id = "s3", firstName = "Son3", lastName = "Ojeda", gender = "Male", birthDate = "1983", fatherId = "ao", motherId = "co", spouseId = "w3"),
            Person(id = "w3", firstName = "Wife3", lastName = "Luna", gender = "Female", birthDate = "1985", spouseId = "s3"),
            // Gen 3: 5 couples/kids across all 3 branches (including You — Unmarried — Partner 4!)
            Person(id = "c1a", firstName = "C1A", lastName = "Ojeda", gender = "Male", birthDate = "2000", fatherId = "s1", motherId = "w1", spouseId = "p1a"),
            Person(id = "p1a", firstName = "P1A", lastName = "Tan", gender = "Female", birthDate = "2001", spouseId = "c1a"),
            Person(id = "c2a", firstName = "C2A", lastName = "Ojeda", gender = "Female", birthDate = "2002", fatherId = "s2", motherId = "w2", spouseId = "h2a"),
            Person(id = "h2a", firstName = "H2A", lastName = "Lim", gender = "Male", birthDate = "2001", spouseId = "c2a"),
            Person(id = "c2b", firstName = "C2B", lastName = "Ojeda", gender = "Female", birthDate = "2004", fatherId = "s2", motherId = "w2"),
            Person(id = "c3a", firstName = "C3A", lastName = "Ojeda", gender = "Male", birthDate = "2003", fatherId = "s3", motherId = "w3", spouseId = "p3a"),
            Person(id = "p3a", firstName = "P3A", lastName = "Go", gender = "Female", birthDate = "2004", spouseId = "c3a"),
            Person(id = "you", firstName = "You", lastName = "Ojeda", gender = "Male", birthDate = "2005", fatherId = "s3", motherId = "w3"),
            Person(id = "p4", firstName = "Partner4", lastName = "Diaz", gender = "Female", birthDate = "2006"),
            Person(id = "c3c", firstName = "C3C", lastName = "Ojeda", gender = "Male", birthDate = "2007", fatherId = "s3", motherId = "w3", spouseId = "p3c"),
            Person(id = "p3c", firstName = "P3C", lastName = "Sy", gender = "Female", birthDate = "2008", spouseId = "c3c"),
            // Gen 4: kids
            Person(id = "g4a", firstName = "G4A", lastName = "Ojeda", gender = "Female", birthDate = "2023", fatherId = "c1a", motherId = "p1a"),
            Person(id = "yk1", firstName = "YourKid1", lastName = "Ojeda", gender = "Female", birthDate = "2024", fatherId = "you", motherId = "p4"),
            Person(id = "yk2", firstName = "YourKid2", lastName = "Ojeda", gender = "Female", birthDate = "2025", fatherId = "you", motherId = "p4")
        )

        // Sub-test 6A: Interior Wife 2 + AO -> Laon on Gen 2 -> auto-switches to Intact Partner Reference Chip beside Son 2!
        val treeA = build22PersonBase().apply {
            add(Person(id = "laon", firstName = "Laon", lastName = "Ojeda", gender = "Male", birthDate = "2008", fatherId = "ao", motherId = "w2", isVerifiedConsanguineousBirth = true))
        }
        val layoutA = TreeGridLayoutEngine.computeLayout(treeA, focalPersonId = "you")
        assertZeroCardOverlaps(layoutA)
        assertEquals("Wife 2 lifts cleanly to AO's row (GenRow 0)", 0, layoutA.nodeByPersonId["w2"]!!.genRow)
        assertEquals("Laon sits cleanly on Son 2's bloodline row (GenRow 1)", 1, layoutA.nodeByPersonId["laon"]!!.genRow)
        val cgmA = layoutA.crossGenMarriages.first { it.upperSpouseId == "w2" && it.lowerSpouseId == "s2" }
        assertFalse("Dense 23-person interior tree MUST auto-switch to Partner Reference mode (zero spaghetti!)", cgmA.useDirectCorridor)
        assertNotNull("Partner Reference ID must be populated", cgmA.partnerRefId)
        val w2Ref = layoutA.linkedReferenceNodes.firstOrNull { it.refId == cgmA.partnerRefId }
        assertNotNull("Wife 2 Partner Reference Chip must sit beside Son 2", w2Ref)
        assertTrue(w2Ref!!.isPartnerMarriageRef)
        assertEquals("ACTIVE", w2Ref.partnerMarriageStatus)
        assertEquals(setOf("c2a", "c2b"), w2Ref.childIds.toSet())
        assertRouterZeroOverlapInvariants(layoutA, treeA)

        // Sub-test 6B: Mutate treeA with `+ Child` on Laon, `+ Spouse` on Laon, AND `+ Add Parents` on Wife 2 -> 0 overlaps & 0 AO clones!
        val laonSp = Person(id = "laon_sp", firstName = "LaonWife", lastName = "Mendez", gender = "Female", birthDate = "2009", spouseId = "laon")
        val laonIdx = treeA.indexOfFirst { it.id == "laon" }
        treeA[laonIdx] = treeA[laonIdx].copy(spouseId = "laon_sp")
        val laonKid = Person(id = "laon_kid", firstName = "LaonJr", lastName = "Ojeda", gender = "Male", birthDate = "2026", fatherId = "laon", motherId = "laon_sp")
        val w2Idx = treeA.indexOfFirst { it.id == "w2" }
        treeA[w2Idx] = treeA[w2Idx].copy(fatherId = "w2_dad", motherId = "w2_mom")
        treeA.addAll(
            listOf(
                laonSp,
                laonKid,
                Person(id = "w2_dad", firstName = "ReyesSr", lastName = "Reyes", gender = "Male", birthDate = "1950", spouseId = "w2_mom"),
                Person(id = "w2_mom", firstName = "ReyesSra", lastName = "Reyes", gender = "Female", birthDate = "1953", spouseId = "w2_dad")
            )
        )
        val layoutMutated = TreeGridLayoutEngine.computeLayout(
            persons = treeA,
            autoCollapseUnclaimedInLaws = false,
            focalPersonId = "you"
        )
        assertZeroCardOverlaps(layoutMutated)
        assertTrue("Adding Wife 2's outside parents must spawn ZERO AO clones", layoutMutated.linkedReferenceNodes.none { it.originPersonId == "ao" })
        assertEquals("ReyesSr prepends to row 0", 0, layoutMutated.nodeByPersonId["w2_dad"]!!.genRow)
        assertEquals("AO & Wife 2 sit together on row 1", 1, layoutMutated.nodeByPersonId["ao"]!!.genRow)
        assertEquals(1, layoutMutated.nodeByPersonId["w2"]!!.genRow)
        assertEquals("Laon & Son 2 stay side-by-side on row 2", layoutMutated.nodeByPersonId["s2"]!!.genRow, layoutMutated.nodeByPersonId["laon"]!!.genRow)
        assertRouterZeroOverlapInvariants(layoutMutated, treeA)

        // Sub-test 6C: Interior Unmarried Partner 4 + AO -> Marco on Gen 2 -> Intact Unmarried Partner Reference beside You!
        val treeC = build22PersonBase().apply {
            add(Person(id = "marco", firstName = "Marco", lastName = "Ojeda", gender = "Male", birthDate = "2025", fatherId = "ao", motherId = "p4", isVerifiedConsanguineousBirth = true))
        }
        val layoutC = TreeGridLayoutEngine.computeLayout(treeC, focalPersonId = "you")
        assertZeroCardOverlaps(layoutC)
        assertEquals("Partner 4 lifts to AO's row (GenRow 0)", 0, layoutC.nodeByPersonId["p4"]!!.genRow)
        assertEquals("Marco sits on GenRow 1 alongside Son 1/2/3", 1, layoutC.nodeByPersonId["marco"]!!.genRow)
        val p4Ref = layoutC.linkedReferenceNodes.firstOrNull { it.originPersonId == "p4" && it.anchorParentId == "you" }
        assertNotNull("Partner 4 Intact Reference Chip must sit beside You", p4Ref)
        assertTrue(p4Ref!!.isPartnerMarriageRef)
        assertEquals("UNMARRIED", p4Ref.partnerMarriageStatus)
        assertEquals(setOf("yk1", "yk2"), p4Ref.childIds.toSet())
        assertRouterZeroOverlapInvariants(layoutC, treeC)

        // Sub-test 6D: Dense 22-person True Lineal Blood Descendant (AO + C2B -> Miguel) -> upgrades cleanly to AO · ↗ G1 Linked Ref!
        val treeD = build22PersonBase().apply {
            add(Person(id = "miguel", firstName = "Miguel", lastName = "Ojeda", gender = "Male", birthDate = "2026", fatherId = "ao", motherId = "c2b", isVerifiedConsanguineousBirth = true))
        }
        val layoutD = TreeGridLayoutEngine.computeLayout(treeD, focalPersonId = "you")
        assertZeroCardOverlaps(layoutD)
        assertEquals("Biological granddaughter C2B MUST stay on GenRow 2", 2, layoutD.nodeByPersonId["c2b"]!!.genRow)
        assertEquals("Miguel sits on GenRow 3", 3, layoutD.nodeByPersonId["miguel"]!!.genRow)
        val aoRef = layoutD.linkedReferenceNodes.firstOrNull { it.originPersonId == "ao" && it.anchorParentId == "c2b" }
        assertNotNull("Dense 23-person lineal descent must use clean AO Linked Reference Card", aoRef)
        assertTrue(aoRef!!.isConsanguineous)
        assertRouterZeroOverlapInvariants(layoutD, treeD)
    }

    // ── Scenario 7: Gender-Neutral Female Founder & Normal-Family Zero-Regression ──
    @Test
    fun scenario7_genderNeutralFemaleFounder_andNormalFamilyUnchanged() {
        // Female founder Maria (Gen 1) + married-in son-in-law Mark (married to daughter Elena Gen 2) -> Baby (Gen 2)
        val maria = Person(id = "maria", firstName = "Maria", lastName = "Cruz", gender = "Female", birthDate = "1955", spouseId = "jose")
        val jose = Person(id = "jose", firstName = "Jose", lastName = "Cruz", gender = "Male", birthDate = "1952", spouseId = "maria")
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1980", fatherId = "jose", motherId = "maria", spouseId = "mark")
        val mark = Person(id = "mark", firstName = "Mark", lastName = "Lim", gender = "Male", birthDate = "1982", spouseId = "elena")
        val baby = Person(id = "baby", firstName = "Baby", lastName = "Cruz", gender = "Female", birthDate = "2008", fatherId = "mark", motherId = "maria", isVerifiedConsanguineousBirth = true)
        val daughterKid = Person(id = "dkid", firstName = "Lina", lastName = "Lim", gender = "Female", birthDate = "2010", fatherId = "mark", motherId = "elena")

        val mirrored = listOf(maria, jose, elena, mark, baby, daughterKid)
        val gen1 = GenerationHierarchyEngine.computeGenerations1Based(mirrored)
        assertEquals("Male in-law Mark lifts side-by-side to Gen 1 beside Maria", 1, gen1["mark"])
        assertEquals("Baby sits on exact same bloodline row as Elena (Gen 2)", 2, gen1["baby"])
        assertEquals(2, gen1["elena"])
        assertEquals(3, gen1["dkid"])
        assertTrue(GenerationHierarchyEngine.validateHierarchy(mirrored, gen1))

        val layout = TreeGridLayoutEngine.computeLayout(mirrored, focalPersonId = "elena")
        assertZeroCardOverlaps(layout)
        assertTrue(layout.crossGenMarriages.any { it.upperSpouseId == "mark" && it.lowerSpouseId == "elena" && it.useDirectCorridor })
        assertRouterZeroOverlapInvariants(layout, mirrored)

        // Pure non-blood stepfamily (0% DNA) MUST keep pure STEPSON / STEPFATHER titles untouched!
        val stepDad = Person(id = "sd", firstName = "Dan", lastName = "Go", gender = "Male", spouseId = "mom")
        val mom = Person(id = "mom", firstName = "Bea", lastName = "Go", gender = "Female", spouseId = "sd")
        val stepSon = Person(id = "ss", firstName = "Leo", lastName = "Tan", gender = "Male", motherId = "mom")
        val pureStepList = listOf(stepDad, mom, stepSon)
        assertEquals("STEPSON", KinshipTitleHelper.resolveTitle(stepSon, stepDad, pureStepList))
        assertEquals("STEPFATHER", KinshipTitleHelper.resolveTitle(stepDad, stepSon, pureStepList))
    }

    // ── Scenario 8: Live-App Co-Parent Validation Parity (Art. 38(3) In-Law WITH Grandchildren + Unmarried Partner) ──
    @Test
    fun scenario8_liveAppCoParentValidation_inLawWithGrandchildrenAndUnmarriedPartner() {
        val juan = Person(
            id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male",
            birthDate = "1952-04-12", spouseId = "s_maria", maritalStatus = "Married", marriageDate = "1974-06-15"
        )
        val maria = Person(
            id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female",
            birthDate = "1955-08-20", spouseId = "s_juan", maritalStatus = "Married", marriageDate = "1974-06-15"
        )
        val pedro = Person(
            id = "s_pedro", firstName = "Pedro", lastName = "Santos", gender = "Male",
            birthDate = "1978-09-14", fatherId = "s_juan", motherId = "s_maria",
            spouseId = "s_clara", maritalStatus = "Married", marriageDate = "2000-02-19"
        )
        val clara = Person(
            id = "s_clara", firstName = "Clara", lastName = "Santos", gender = "Female",
            birthDate = "1980-11-05", spouseId = "s_pedro", maritalStatus = "Married", marriageDate = "2000-02-19"
        )
        val ana = Person(
            id = "s_ana", firstName = "Ana", lastName = "Santos", gender = "Female",
            birthDate = "2001-02-17", fatherId = "s_pedro", motherId = "s_clara"
        )
        val sofia = Person(
            id = "s_sofia", firstName = "Sofia", lastName = "Santos", gender = "Female",
            birthDate = "2003-04-21", fatherId = "s_pedro", motherId = "s_clara"
        )
        val renzo = Person(
            id = "s_renzo", firstName = "Renzo", lastName = "Santos", gender = "Male",
            birthDate = "2004-01-19", fatherId = "s_pedro", motherId = "s_clara", maritalStatus = "Single"
        )
        val liza = Person(
            id = "s_liza", firstName = "Liza", lastName = "Diaz", gender = "Female",
            birthDate = "2005-05-27", maritalStatus = "Single"
        )
        val kyla = Person(
            id = "s_kyla", firstName = "Kyla", lastName = "Santos", gender = "Female",
            birthDate = "2024-03-11", fatherId = "s_renzo", motherId = "s_liza"
        )
        val members = listOf(juan, maria, pedro, clara, ana, sofia, renzo, liza, kyla)
        val service = com.example.btproject2.service.FamilyRelationshipService()

        // 1. Juan + Clara (Father-in-Law + Daughter-in-Law WHO SHARE GRANDCHILDREN Ana & Sofia!):
        //    MUST be caught by validateCoParents in BOTH fast and deep modes, marked override-eligible, and NOT blood-related.
        val coInLawDeep = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(juan, clara, members, skipDeepTraces = false)
        val coInLawFast = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(juan, clara, members, skipDeepTraces = true)
        assertFalse("Father-in-Law + Daughter-in-Law must be flagged even when they share grandchildren", coInLawDeep.isValid)
        assertFalse("Fast dropdown co-parent check must also flag Father-in-Law + Daughter-in-Law", coInLawFast.isValid)
        assertTrue(
            "Art. 38(3) in-law co-parents must qualify for Policy 1 biological birth confirmation",
            com.example.btproject2.engine.FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coInLawDeep)
        )
        assertFalse(
            "Father-in-Law + Daughter-in-Law share 0% blood (must NOT be mislabeled Pedigree Collapse)",
            com.example.btproject2.engine.FamilyLinkValidator.areCoParentsBloodRelated(juan, clara, members)
        )

        // 2. Unconfirmed Laon through FamilyRelationshipService MUST cite Art. 38(3) cleanly — NEVER bogus 1974 marriage date or bigamy!
        val unconfirmedLaon = Person(
            id = "s_laon", firstName = "Laon", lastName = "Santos", gender = "Male",
            birthDate = "2005-01-01", fatherId = "s_juan", motherId = "s_clara",
            isVerifiedConsanguineousBirth = false
        )
        val mapUnconfirmed = (members + unconfirmedLaon).associateBy { it.id }
        val serviceUnconfirmed = service.checkProposedRelationship(
            type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT,
            primaryPersonId = unconfirmedLaon.id,
            secondaryPersonId = juan.id,
            tree = mapUnconfirmed,
            role = com.example.btproject2.service.FamilyRelationshipService.ParentRole.FATHER,
            allowSpouseCoParent = true
        )
        assertFalse("Unconfirmed Art. 38(3) birth should require confirmation", serviceUnconfirmed.isAllowed)
        assertFalse(
            "Biological co-parent check must NEVER leak Juan's 1974 marriage date with Maria",
            serviceUnconfirmed.reason.contains("1974")
        )
        assertFalse(
            "Biological co-parent check must NEVER claim bigamy/remarriage",
            serviceUnconfirmed.reason.contains("undissolved existing marriage", ignoreCase = true)
        )

        // 3. Confirmed Laon (after user taps "Yes, Record Child (Unmarried · Prohibited)") MUST save cleanly!
        val confirmedLaon = unconfirmedLaon.copy(isVerifiedConsanguineousBirth = true)
        val mapConfirmed = (members + confirmedLaon).associateBy { it.id }
        val serviceConfirmedFather = service.checkProposedRelationship(
            type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT,
            primaryPersonId = confirmedLaon.id,
            secondaryPersonId = juan.id,
            tree = mapConfirmed,
            role = com.example.btproject2.service.FamilyRelationshipService.ParentRole.FATHER,
            allowSpouseCoParent = true
        )
        val serviceConfirmedMother = service.checkProposedRelationship(
            type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT,
            primaryPersonId = confirmedLaon.id,
            secondaryPersonId = clara.id,
            tree = mapConfirmed,
            role = com.example.btproject2.service.FamilyRelationshipService.ParentRole.MOTHER,
            allowSpouseCoParent = true
        )
        assertTrue("Confirmed Laon father link must be allowed: ${serviceConfirmedFather.reason}", serviceConfirmedFather.isAllowed)
        assertTrue("Confirmed Laon mother link must be allowed: ${serviceConfirmedMother.reason}", serviceConfirmedMother.isAllowed)

        // 4. Juan (married to Maria in 1974) + Liza (unmarried partner of Renzo, b. 2005, 0% blood, NOT married-in-law):
        //    MUST be allowed cleanly without bogus 1974 marriage date or bigamy errors!
        val coUnmarried = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(juan, liza, members, skipDeepTraces = false)
        assertTrue("Unmarried non-blood partner Liza must NOT be blocked by Art. 38: ${coUnmarried.errors}", coUnmarried.isValid)
        val marco = Person(
            id = "s_marco", firstName = "Marco", lastName = "Santos", gender = "Male",
            birthDate = "2025-02-01", fatherId = "s_juan", motherId = "s_liza"
        )
        val mapMarco = (members + marco).associateBy { it.id }
        val serviceMarco = service.checkProposedRelationship(
            type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT,
            primaryPersonId = marco.id,
            secondaryPersonId = juan.id,
            tree = mapMarco,
            role = com.example.btproject2.service.FamilyRelationshipService.ParentRole.FATHER,
            allowSpouseCoParent = true
        )
        assertTrue("Biological child Marco (Juan + unmarried Liza) must save cleanly: ${serviceMarco.reason}", serviceMarco.isAllowed)
    }

    // ── Scenario 9: Live-App Focal-Person Stability (Searching/Focusing Clara, Liza, or Reyes Sr. NEVER splits roots!) ──
    @Test
    fun scenario9_switchingFocalToClaraOrLizaOrReyesSr_neverSplitsRootsOrSpawnsDuplicateLinkedRefs() {
        val base = listOf(
            Person(id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952", spouseId = "s_maria"),
            Person(id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1955", spouseId = "s_juan"),
            Person(id = "s_roberto", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1975", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_elena"),
            Person(id = "s_elena", firstName = "Elena", lastName = "Santos", gender = "Female", birthDate = "1977", spouseId = "s_roberto"),
            Person(id = "s_pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1978", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_clara"),
            Person(id = "s_clara", firstName = "Clara", lastName = "Santos", gender = "Female", birthDate = "1980", spouseId = "s_pedro"),
            Person(id = "s_tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1981", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_lorna"),
            Person(id = "s_lorna", firstName = "Lorna", lastName = "Santos", gender = "Female", birthDate = "1981", spouseId = "s_tomas"),
            Person(id = "s_ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "2001", fatherId = "s_pedro", motherId = "s_clara"),
            Person(id = "s_sofia", firstName = "Sofia", lastName = "Santos", gender = "Female", birthDate = "2003", fatherId = "s_pedro", motherId = "s_clara"),
            Person(id = "s_renzo", firstName = "Renzo", lastName = "Santos", gender = "Male", birthDate = "2004", fatherId = "s_tomas", motherId = "s_lorna"),
            Person(id = "s_liza", firstName = "Liza", lastName = "Diaz", gender = "Female", birthDate = "2005"),
            Person(id = "s_kyla", firstName = "Kyla", lastName = "Santos", gender = "Female", birthDate = "2024", fatherId = "s_renzo", motherId = "s_liza"),
            Person(id = "s_liam", firstName = "Liam", lastName = "Santos", gender = "Male", birthDate = "2025", fatherId = "s_renzo", motherId = "s_liza"),
            Person(id = "s_laon", firstName = "Laon", lastName = "Santos", gender = "Male", birthDate = "2005", fatherId = "s_juan", motherId = "s_clara", isVerifiedConsanguineousBirth = true)
        )

        // Check switching focal across Juan, Pedro, Clara, Laon, Renzo, and Liza!
        for (focalId in listOf("s_juan", "s_pedro", "s_clara", "s_laon", "s_renzo", "s_liza")) {
            val layout = TreeGridLayoutEngine.computeLayout(base, focalPersonId = focalId)
            assertZeroCardOverlaps(layout)
            val claraRefs = layout.linkedReferenceNodes.filter { it.originPersonId == "s_clara" }
            assertEquals(
                "Focal=$focalId: Clara must have at most ONE Partner Reference Chip (never Linked(2)!), got ${claraRefs.size}",
                1,
                claraRefs.size
            )
            assertTrue(
                "Focal=$focalId: Liza must NEVER spawn a detached Linked Reference Card (must stay bridged beside Renzo)",
                layout.linkedReferenceNodes.none { it.originPersonId == "s_liza" }
            )
            assertEquals(
                "Focal=$focalId: Clara must stay side-by-side with Juan on GenRow 0",
                layout.nodeByPersonId["s_juan"]!!.genRow,
                layout.nodeByPersonId["s_clara"]!!.genRow
            )
            assertRouterZeroOverlapInvariants(layout, base)
        }

        // Now add Clara's outside father Reyes Sr. and focus Clara AND Reyes Sr.!
        val withReyes = base.map { if (it.id == "s_clara") it.copy(fatherId = "s_reyes") else it } +
            Person(id = "s_reyes", firstName = "Reyes", lastName = "Reyes", gender = "Male", birthDate = "1950")
        for (focalId in listOf("s_juan", "s_clara", "s_reyes")) {
            val layout = TreeGridLayoutEngine.computeLayout(withReyes, autoCollapseUnclaimedInLaws = false, focalPersonId = focalId)
            assertZeroCardOverlaps(layout)
            assertTrue(
                "Focal=$focalId: Adding Reyes Sr. must spawn ZERO Juan clones",
                layout.linkedReferenceNodes.none { it.originPersonId == "s_juan" }
            )
            assertTrue(
                "Focal=$focalId: Liza must remain bridged beside Renzo (0 Liza clones)",
                layout.linkedReferenceNodes.none { it.originPersonId == "s_liza" }
            )
            assertEquals("Focal=$focalId: Reyes Sr. prepends to GenRow 0", 0, layout.nodeByPersonId["s_reyes"]!!.genRow)
            assertEquals("Focal=$focalId: Juan & Clara sit together on GenRow 1", 1, layout.nodeByPersonId["s_juan"]!!.genRow)
            assertEquals(1, layout.nodeByPersonId["s_clara"]!!.genRow)
            assertRouterZeroOverlapInvariants(layout, withReyes)
        }

        // Unmarried biological co-parent Liza (b. 2005) must show CO-PARENT (NEVER Clan Matriarch!) for BOTH Renzo & Juan!
        val withMarco = base + Person(
            id = "s_marco", firstName = "Marco", lastName = "Santos", gender = "Male",
            birthDate = "2025", fatherId = "s_juan", motherId = "s_liza"
        )
        val liza = withMarco.first { it.id == "s_liza" }
        val renzo = withMarco.first { it.id == "s_renzo" }
        val juan = withMarco.first { it.id == "s_juan" }
        assertEquals("CO-PARENT", KinshipTitleHelper.resolveTitle(liza, renzo, withMarco))
        assertEquals("CO-PARENT", KinshipTitleHelper.resolveTitle(liza, juan, withMarco))
    }

    // ── Scenario 10: 0%-Blood Grandson's Wife Grace + Juan -> Nozel (ZERO false "biological aunt" & Eligible!) ──
    @Test
    fun scenario10_graceMarriedToGrandsonCarlo_plusJuan_toNozel_eligibleZeroFalseAuntAndCleanTreeLayout() {
        val juan = Person(id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952-04-12", spouseId = "s_maria", maritalStatus = "Married", marriageDate = "1974-06-15")
        val maria = Person(id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1955-08-20", spouseId = "s_juan", maritalStatus = "Married", marriageDate = "1974-06-15")
        val pedro = Person(id = "s_pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1978-09-14", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_clara", maritalStatus = "Married")
        val clara = Person(id = "s_clara", firstName = "Clara", lastName = "Santos", gender = "Female", birthDate = "1980-11-05", spouseId = "s_pedro", maritalStatus = "Married")
        val tomas = Person(id = "s_tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1981-01-25", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_lorna", maritalStatus = "Married")
        val lorna = Person(id = "s_lorna", firstName = "Lorna", lastName = "Santos", gender = "Female", birthDate = "1981-06-18", spouseId = "s_tomas", maritalStatus = "Married")
        val carlo = Person(id = "s_carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2001-07-09", fatherId = "s_tomas", motherId = "s_lorna", spouseId = "s_grace", maritalStatus = "Married")
        val grace = Person(id = "s_grace", firstName = "Grace", middleName = "Chua", lastName = "Santos", gender = "Female", birthDate = "2002-03-14", spouseId = "s_carlo", maritalStatus = "Married")
        val ana = Person(id = "s_ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "2001-02-17", fatherId = "s_pedro", motherId = "s_clara")
        val sofia = Person(id = "s_sofia", firstName = "Sofia", lastName = "Santos", gender = "Female", birthDate = "2003-04-21", fatherId = "s_pedro", motherId = "s_clara")
        val kyla = Person(id = "s_kyla", firstName = "Kyla", lastName = "Santos", gender = "Female", birthDate = "2024-03-11", fatherId = "s_carlo", motherId = "s_grace")
        val tree = listOf(juan, maria, pedro, clara, tomas, lorna, carlo, grace, ana, sofia, kyla)

        val draftNozel = Person(
            id = "__draft_new_member__",
            firstName = "Nozel",
            lastName = "Santos",
            gender = "Male",
            birthDate = "2025-01-10",
            fatherId = juan.id
        )

        // 1. FamilyLinkValidator.validateParentChild MUST NOT falsely call 0%-blood Grace "biological aunt" of Nozel,
        //    and flags Art. 38(3) multi-gen Lineal Affinity as Policy 1 override-eligible (passes once confirmed).
        val pcGrace = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(
            parent = grace,
            child = draftNozel,
            role = "mother",
            allPersons = tree,
            checkCoParents = true
        )
        assertFalse(
            "0%-blood in-law Grace must NEVER be falsely called biological aunt of Nozel: ${pcGrace.errors.map { it.message }}",
            pcGrace.errors.any { it.message.contains("aunt", ignoreCase = true) }
        )
        assertTrue(
            "Grandfather-in-Law (Juan) + Granddaughter-in-Law (Grace) must flag Art. 38(3) Lineal Affinity for Policy 1 review",
            !pcGrace.isValid && com.example.btproject2.engine.FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(pcGrace)
        )
        val pcGraceConfirmed = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(
            parent = grace,
            child = draftNozel.copy(isVerifiedConsanguineousBirth = true),
            role = "mother",
            allPersons = tree,
            checkCoParents = true,
            allowConsanguineousParentageReview = true
        )
        assertTrue(
            "After Policy 1 confirmation, Grace + Juan -> Nozel passes cleanly: ${pcGraceConfirmed.errors.map { it.message }}",
            pcGraceConfirmed.isValid
        )

        // 2. MemberLinkingEligibilityEngine MUST list Grace in Eligible (NOT Restricted!), plus Clara/Lorna/Ana/Sofia in Eligible!
        val partition = com.example.btproject2.engine.MemberLinkingEligibilityEngine.evaluateCandidates(
            role = com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole.MOTHER,
            draftPerson = draftNozel,
            allMembers = tree,
            otherParent = juan,
            allowConsanguineousCoParentsForReview = true
        )
        assertTrue(
            "Grace Chua Santos MUST be in Eligible (never Restricted as biological aunt!). Restricted reasons: ${partition.restricted.map { "${it.person.firstName}: ${it.reason}" }}",
            partition.eligible.any { it.person.id == grace.id }
        )
        assertFalse(
            "Grace must NOT be in Restricted",
            partition.restricted.any { it.person.id == grace.id }
        )
        assertTrue("Clara (Art. 38) stays Eligible for confirmation", partition.eligible.any { it.person.id == clara.id })
        assertTrue("Ana (Pedigree Collapse) stays Eligible for confirmation", partition.eligible.any { it.person.id == ana.id })
        assertTrue("Sofia (Pedigree Collapse) stays Eligible for confirmation", partition.eligible.any { it.person.id == sofia.id })
        assertTrue("Toddler Kyla (1 yr old at Nozel's birth) stays Restricted for real biological age < 12", partition.restricted.any { it.person.id == kyla.id })

        // 3. Adaptive Direction D tree layout with Nozel (Juan + Grace) renders cleanly with ZERO overlaps
        //    as a 0%-blood prohibited Art. 38(3) bridge (SINGLE solid red line, isPedigreeCollapse = false — NEVER double ══ rails!).
        val savedNozel = draftNozel.copy(id = "s_nozel", motherId = grace.id)
        val withNozel = tree + savedNozel
        val layout = TreeGridLayoutEngine.computeLayout(withNozel, focalPersonId = "s_carlo")
        assertZeroCardOverlaps(layout)
        assertEquals("Grace lifts cleanly to Juan's GenRow 0", 0, layout.nodeByPersonId["s_grace"]!!.genRow)
        assertEquals("Nozel sits cleanly on GenRow 1 alongside Pedro & Tomas", 1, layout.nodeByPersonId["s_nozel"]!!.genRow)
        assertTrue(
            "Juan + Grace -> Nozel (0% blood) must render as a prohibited SINGLE red line (isProhibited=true, isPedigreeCollapse=false)",
            layout.unmarriedCoParentUnions.any {
                ((it.fatherId == "s_juan" && it.motherId == "s_grace") || (it.fatherId == "s_grace" && it.motherId == "s_juan")) &&
                    it.isProhibitedConsanguineous && !it.isPedigreeCollapse
            }
        )
        assertTrue(
            "Carlo ♥ Grace cross-gen marriage must stay intact",
            layout.crossGenMarriages.any { it.upperSpouseId == "s_grace" && it.lowerSpouseId == "s_carlo" }
        )
        assertRouterZeroOverlapInvariants(layout, withNozel)
    }

    // ── Scenario 11: Real-Time Generation-Lane Auto-Adjuster (Carmella -> Lorna + Tomas stays Gen 2; Gen 3 Grace -> Gen 1 Juan auto-pushes to Gen 2!) ──
    @Test
    fun scenario11_realtimeGenAutoAdjuster_tomasCarmellaLornaAndGen3GraceLinkedToGen1Juan() {
        val juan = Person(id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952-04-12", spouseId = "s_maria", maritalStatus = "Married")
        val maria = Person(id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1955-08-20", spouseId = "s_juan", maritalStatus = "Married")
        val roberto = Person(id = "s_roberto", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1975-03-10", fatherId = "s_juan", motherId = "s_maria")
        val pedro = Person(id = "s_pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1978-09-14", fatherId = "s_juan", motherId = "s_maria")
        val carmella = Person(id = "s_carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1979-05-01", fatherId = "s_juan", motherId = "s_maria")

        // 11A: Tomas (Gen 2) + Lorna (now Carmella's daughter -> Gen 3!) — BOTH while still marked married AND after Fix Wizard unlinks marriage!
        val tomasMarried = Person(
            id = "s_tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1981-01-25",
            fatherId = "s_juan", motherId = "s_maria", spouseId = "s_lorna", maritalStatus = "Married",
            marriageRecords = listOf(com.example.btproject2.models.MarriageRecord(spouseId = "s_lorna", startDate = "2000-12-10", status = "Active"))
        )
        val lornaMarried = Person(
            id = "s_lorna", firstName = "Lorna", lastName = "Santos", gender = "Female", birthDate = "1981-06-18",
            motherId = "s_carmella", spouseId = "s_tomas", maritalStatus = "Married",
            marriageRecords = listOf(com.example.btproject2.models.MarriageRecord(spouseId = "s_tomas", startDate = "2000-12-10", status = "Active"))
        )
        val carlo = Person(id = "s_carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2001-07-09", fatherId = "s_tomas", motherId = "s_lorna", spouseId = "s_grace", isVerifiedConsanguineousBirth = true)
        val grace = Person(id = "s_grace", firstName = "Grace", lastName = "Santos", gender = "Female", birthDate = "2002-03-14", spouseId = "s_carlo")
        val paolo = Person(id = "s_paolo", firstName = "Paolo", lastName = "Santos", gender = "Male", birthDate = "2004-08-12", fatherId = "s_tomas", motherId = "s_lorna", isVerifiedConsanguineousBirth = true)
        val renzo = Person(id = "s_renzo", firstName = "Renzo", lastName = "Santos", gender = "Male", birthDate = "2004-01-19", fatherId = "s_tomas", motherId = "s_lorna", isVerifiedConsanguineousBirth = true)
        val kyla = Person(id = "s_kyla", firstName = "Kyla", lastName = "Santos", gender = "Female", birthDate = "2024-03-11", fatherId = "s_renzo")

        val treeBeforeUnlink = listOf(juan, maria, roberto, pedro, carmella, tomasMarried, lornaMarried, carlo, grace, paolo, renzo, kyla)
        val gensBefore = GenerationHierarchyEngine.computeGenerations1Based(treeBeforeUnlink)
        assertEquals("Juan & Maria = Gen 1", 1, gensBefore["s_juan"])
        assertEquals("Carmella = Gen 2", 2, gensBefore["s_carmella"])
        assertEquals("Tomas MUST stay on Gen 2 beside Carmella/Roberto/Pedro even before unlink!", 2, gensBefore["s_tomas"])
        assertEquals("Lorna (Carmella's daughter) = Gen 3", 3, gensBefore["s_lorna"])
        assertEquals("Carlo/Paolo/Renzo = Gen 4", 4, gensBefore["s_carlo"])
        assertEquals("Kyla = Gen 5", 5, gensBefore["s_kyla"])
        assertTrue(GenerationHierarchyEngine.validateHierarchy(treeBeforeUnlink, gensBefore))

        val tomasUnlinked = tomasMarried.copy(spouseId = null, maritalStatus = "Single", marriageDate = "", marriageRecords = emptyList())
        val lornaUnlinked = lornaMarried.copy(spouseId = null, maritalStatus = "Single", marriageDate = "", marriageRecords = emptyList())
        val treeAfterUnlink = listOf(juan, maria, roberto, pedro, carmella, tomasUnlinked, lornaUnlinked, carlo, grace, paolo, renzo, kyla)
        val gensAfter = GenerationHierarchyEngine.computeGenerations1Based(treeAfterUnlink)
        assertEquals("After Fix Wizard unlink: Tomas MUST stay cleanly on Gen 2!", 2, gensAfter["s_tomas"])
        assertEquals("After Fix Wizard unlink: Lorna stays on Gen 3 under Carmella!", 3, gensAfter["s_lorna"])
        assertEquals("After Fix Wizard unlink: Carlo stays on Gen 4!", 4, gensAfter["s_carlo"])

        val layoutAfter = TreeGridLayoutEngine.computeLayout(treeAfterUnlink, focalPersonId = "s_carmella")
        assertZeroCardOverlaps(layoutAfter)
        assertEquals("Tomas sits on GenRow 1 beside Carmella", layoutAfter.nodeByPersonId["s_carmella"]!!.genRow, layoutAfter.nodeByPersonId["s_tomas"]!!.genRow)
        assertEquals("Lorna sits on GenRow 2 under Carmella", layoutAfter.nodeByPersonId["s_carmella"]!!.genRow + 1, layoutAfter.nodeByPersonId["s_lorna"]!!.genRow)
        assertTrue(
            "Tomas Linked Reference Card must appear beside Lorna on Gen 3",
            layoutAfter.linkedReferenceNodes.any { it.originPersonId == "s_tomas" && it.anchorParentId == "s_lorna" }
        )
        assertRouterZeroOverlapInvariants(layoutAfter, treeAfterUnlink)

        // 11B: Gen 3 Grace (married to Gen 3 Carlo) gets linked as biological child of Gen 1 Juan -> AUTO-PUSHES to Gen 2!
        val tomasNormal = Person(id = "s_tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1981-01-25", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_lorna")
        val lornaNormal = Person(id = "s_lorna", firstName = "Lorna", lastName = "Santos", gender = "Female", birthDate = "1981-06-18", spouseId = "s_tomas")
        val carloNormal = Person(id = "s_carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2001-07-09", fatherId = "s_tomas", motherId = "s_lorna", spouseId = "s_grace")
        val graceBefore = Person(id = "s_grace", firstName = "Grace", lastName = "Santos", gender = "Female", birthDate = "2002-03-14", spouseId = "s_carlo")
        val carloGraceKid = Person(id = "s_cgk", firstName = "Gabe", lastName = "Santos", gender = "Male", birthDate = "2024-05-01", fatherId = "s_carlo", motherId = "s_grace")

        val baseBefore = listOf(juan, maria, roberto, pedro, tomasNormal, lornaNormal, carloNormal, graceBefore, carloGraceKid)
        assertEquals("Before linking Juan as father: Grace sits on Gen 3 beside Carlo", 3, GenerationHierarchyEngine.computeGenerations1Based(baseBefore)["s_grace"])

        val graceChildOfJuan = graceBefore.copy(fatherId = "s_juan")
        val baseAfterGraceLinkedToJuan = listOf(juan, maria, roberto, pedro, tomasNormal, lornaNormal, carloNormal, graceChildOfJuan, carloGraceKid)
        val gensGraceAdjusted = GenerationHierarchyEngine.computeGenerations1Based(baseAfterGraceLinkedToJuan)
        assertEquals("Gen 3 Grace linked as child of Gen 1 Juan MUST auto-adjust UP into Gen 2!", 2, gensGraceAdjusted["s_grace"])
        assertEquals("Carlo stays cleanly on Gen 3", 3, gensGraceAdjusted["s_carlo"])
        assertEquals("Child Gabe stays cleanly on Gen 4 below both Grace (Gen 2) and Carlo (Gen 3)", 4, gensGraceAdjusted["s_cgk"])
        assertTrue(GenerationHierarchyEngine.validateHierarchy(baseAfterGraceLinkedToJuan, gensGraceAdjusted))

        val layoutGraceAdjusted = TreeGridLayoutEngine.computeLayout(baseAfterGraceLinkedToJuan, focalPersonId = "s_juan")
        assertZeroCardOverlaps(layoutGraceAdjusted)
        assertEquals("Grace renders on GenRow 1 (Gen 2) beside Tomas/Pedro/Roberto", 1, layoutGraceAdjusted.nodeByPersonId["s_grace"]!!.genRow)
        assertEquals("Carlo renders on GenRow 2 (Gen 3)", 2, layoutGraceAdjusted.nodeByPersonId["s_carlo"]!!.genRow)
        assertRouterZeroOverlapInvariants(layoutGraceAdjusted, baseAfterGraceLinkedToJuan)

        // 11C: Outside brand-new parent Henry Go (NOT related to Juan) added to Gen 3 Grace -> Henry aligns on Gen 2, Grace stays Gen 3 beside Carlo!
        val henryOutside = Person(id = "s_henry", firstName = "Henry", lastName = "Go", gender = "Male", birthDate = "1978-01-01")
        val graceWithOutsideDad = graceBefore.copy(fatherId = "s_henry")
        val outsideTree = listOf(juan, maria, roberto, pedro, tomasNormal, lornaNormal, carloNormal, graceWithOutsideDad, henryOutside)
        val gensOutside = GenerationHierarchyEngine.computeGenerations1Based(outsideTree)
        assertEquals("Outside father-in-law Henry aligns on Gen 2", 2, gensOutside["s_henry"])
        assertEquals("Grace stays on Gen 3 beside her husband Carlo", 3, gensOutside["s_grace"])
        assertEquals("Carlo stays on Gen 3", 3, gensOutside["s_carlo"])
    }

    // ── Scenario 12: Real-Time Pedigree Auto-Updater + Clone/Red-Line Vanish + Spouse vs Co-Parent Separation ──
    @Test
    fun scenario12_unlinkLornaFromCarmella_clearsCloneRedLinesAndSeparatesSpouseFromCoParent() {
        val juan = Person(id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1948-03-14", spouseId = "s_maria")
        val maria = Person(id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1951-08-22", spouseId = "s_juan")
        val roberto = Person(id = "s_roberto", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1974-05-10", fatherId = "s_juan", motherId = "s_maria")
        val pedro = Person(id = "s_pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1977-11-03", fatherId = "s_juan", motherId = "s_maria")
        val carmella = Person(id = "s_carmella", firstName = "Carmella", lastName = "Santos", gender = "Male", birthDate = "1979-04-12", fatherId = "s_juan", motherId = "s_maria")
        val tomasUnmarried = Person(id = "s_tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1981-01-25", fatherId = "s_juan", motherId = "s_maria", spouseId = null, maritalStatus = "Single")
        val lornaUnlinked = Person(id = "s_lorna", firstName = "Lorna", lastName = "Santos", gender = "Female", birthDate = "1981-06-18", fatherId = null, spouseId = null, maritalStatus = "Single")
        // Stale isVerifiedConsanguineousBirth = true leftover from before Lorna was unlinked from Carmella!
        val carloStale = Person(id = "s_carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2001-07-09", fatherId = "s_tomas", motherId = "s_lorna", isVerifiedConsanguineousBirth = true, consanguineousParentageNote = "Uncle & Niece")
        val paoloStale = Person(id = "s_paolo", firstName = "Paolo", lastName = "Santos", gender = "Male", birthDate = "2004-08-12", fatherId = "s_tomas", motherId = "s_lorna", isVerifiedConsanguineousBirth = true, consanguineousParentageNote = "Uncle & Niece")
        val renzoStale = Person(id = "s_renzo", firstName = "Renzo", lastName = "Santos", gender = "Male", birthDate = "2004-01-19", fatherId = "s_tomas", motherId = "s_lorna", isVerifiedConsanguineousBirth = true, consanguineousParentageNote = "Uncle & Niece")

        val unlinkedTreeWithStaleFlags = listOf(juan, maria, roberto, pedro, carmella, tomasUnmarried, lornaUnlinked, carloStale, paoloStale, renzoStale)
        val staleMap = unlinkedTreeWithStaleFlags.associateBy { it.id }

        // 12A: Live single-source-of-truth validator IMMEDIATELY recognizes stale flags as NOT prohibited!
        assertFalse("Carlo must NOT be treated as prohibited after Lorna is unlinked from Carmella", FamilyLinkValidator.isActivelyProhibitedBirth(carloStale, staleMap))
        assertFalse("Paolo must NOT be treated as prohibited after Lorna is unlinked from Carmella", FamilyLinkValidator.isActivelyProhibitedBirth(paoloStale, staleMap))
        assertFalse("Renzo must NOT be treated as prohibited after Lorna is unlinked from Carmella", FamilyLinkValidator.isActivelyProhibitedBirth(renzoStale, staleMap))
        assertNull("Carlo badge must be null (never stale UNMARRIED · PROHIBITED)", FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(carloStale, staleMap))

        // Real-time auto-updater computes exact cleanup for Carlo, Paolo, and Renzo!
        val cleanupRecs = FamilyLinkValidator.computeConsanguineousBirthReconciliations(unlinkedTreeWithStaleFlags)
        assertEquals(setOf("s_carlo", "s_paolo", "s_renzo"), cleanupRecs.map { it.child.id }.toSet())
        assertTrue("All 3 children must be reconciled to false", cleanupRecs.all { !it.shouldBeVerifiedConsanguineous && it.note.isEmpty() })

        // Even BEFORE Firestore finishes reconciling, TreeGridLayoutEngine renders ZERO Lorna clones and ZERO red lines!
        val layoutUnlinked = TreeGridLayoutEngine.computeLayout(unlinkedTreeWithStaleFlags, focalPersonId = "s_carmella")
        assertZeroCardOverlaps(layoutUnlinked)
        assertEquals("Tomas sits on GenRow 1", 1, layoutUnlinked.nodeByPersonId["s_tomas"]!!.genRow)
        assertEquals("Lorna sits beside Tomas on GenRow 1", 1, layoutUnlinked.nodeByPersonId["s_lorna"]!!.genRow)
        assertTrue(
            "Dashed clone of Lorna MUST vanish completely when Lorna is unlinked from Carmella",
            layoutUnlinked.linkedReferenceNodes.none { it.originPersonId == "s_lorna" }
        )
        assertEquals(
            "◆ Linked badge count for Lorna must be 0",
            0,
            layoutUnlinked.linkedRefCountByOriginId["s_lorna"] ?: 0
        )
        assertTrue(
            "ZERO red double-line consanguineousUnions must remain once Lorna is unlinked",
            layoutUnlinked.consanguineousUnions.isEmpty()
        )
        val normalBridge = layoutUnlinked.unmarriedCoParentUnions.firstOrNull {
            (it.fatherId == "s_tomas" && it.motherId == "s_lorna") || (it.fatherId == "s_lorna" && it.motherId == "s_tomas")
        }
        assertNotNull("Tomas & Lorna must bridge cleanly side-by-side as normal Unmarried Co-Parents", normalBridge)
        assertFalse("Tomas & Lorna bridge must NOT be flagged prohibited/red", normalBridge!!.isProhibitedConsanguineous)
        assertRouterZeroOverlapInvariants(layoutUnlinked, unlinkedTreeWithStaleFlags)

        // 12B: Re-linking Lorna BACK under Carmella -> Real-time auto-updater turns ON Pedigree Collapse automatically!
        val lornaRelinked = lornaUnlinked.copy(fatherId = "s_carmella")
        val carloClean = carloStale.copy(isVerifiedConsanguineousBirth = false, consanguineousParentageNote = "")
        val paoloClean = paoloStale.copy(isVerifiedConsanguineousBirth = false, consanguineousParentageNote = "")
        val renzoClean = renzoStale.copy(isVerifiedConsanguineousBirth = false, consanguineousParentageNote = "")
        val relinkedBeforeSync = listOf(juan, maria, roberto, pedro, carmella, tomasUnmarried, lornaRelinked, carloClean, paoloClean, renzoClean)

        val enableRecs = FamilyLinkValidator.computeConsanguineousBirthReconciliations(relinkedBeforeSync)
        assertEquals(setOf("s_carlo", "s_paolo", "s_renzo"), enableRecs.map { it.child.id }.toSet())
        assertTrue("All 3 children must auto-enable Pedigree Collapse on re-link", enableRecs.all { it.shouldBeVerifiedConsanguineous })

        val recById = enableRecs.associateBy { it.child.id }
        val relinkedAfterSync = relinkedBeforeSync.map { p ->
            recById[p.id]?.let { r ->
                p.copy(isVerifiedConsanguineousBirth = r.shouldBeVerifiedConsanguineous, consanguineousParentageNote = r.note)
            } ?: p
        }
        val layoutRelinked = TreeGridLayoutEngine.computeLayout(relinkedAfterSync, focalPersonId = "s_carmella")
        assertZeroCardOverlaps(layoutRelinked)
        assertEquals("Tomas stays on GenRow 1 (Gen 2)", 1, layoutRelinked.nodeByPersonId["s_tomas"]!!.genRow)
        assertEquals("Lorna moves back down to GenRow 2 (Gen 3) under Carmella", 2, layoutRelinked.nodeByPersonId["s_lorna"]!!.genRow)
        assertTrue(
            "Tomas Linked Reference Card returns beside Lorna with red consanguineous styling",
            layoutRelinked.linkedReferenceNodes.any { it.originPersonId == "s_tomas" && it.anchorParentId == "s_lorna" && it.isConsanguineous }
        )
        assertTrue(
            "All 3 shared children must emit consanguineousUnions with PEDIGREE COLLAPSE",
            layoutRelinked.consanguineousUnions.map { it.childId }.toSet() == setOf("s_carlo", "s_paolo", "s_renzo") &&
                layoutRelinked.consanguineousUnions.all { it.isPedigreeCollapse && it.badgeLabel == "PEDIGREE COLLAPSE" }
        )

        // 12C: Single-source-of-truth Spouse vs. Unmarried Co-Parent separation!
        assertTrue(
            "Unmarried Tomas must have ZERO explicit marital spouses (Spouse row = Not documented, never Lorna!)",
            FamilyLinkValidator.findExplicitMaritalSpouses(tomasUnmarried, unlinkedTreeWithStaleFlags).isEmpty()
        )
        assertEquals(
            "Tomas must list Lorna ONLY under Unmarried Co-Parents",
            listOf("s_lorna"),
            FamilyLinkValidator.findUnmarriedCoParents(tomasUnmarried, unlinkedTreeWithStaleFlags).map { it.id }
        )
        assertEquals(
            "Married Juan must list Maria under Explicit Marital Spouses",
            listOf("s_maria"),
            FamilyLinkValidator.findExplicitMaritalSpouses(juan, unlinkedTreeWithStaleFlags).map { it.id }
        )
        assertTrue(
            "Married Juan must have ZERO Unmarried Co-Parents",
            FamilyLinkValidator.findUnmarriedCoParents(juan, unlinkedTreeWithStaleFlags).isEmpty()
        )

        // 12D: Regression Guard — Tomas also having a Pedigree Collapse child (Darius) with his sister Luna
        // must NEVER falsely flag Tomas as the "biological uncle" of his normal sons Carlo/Paolo/Renzo!
        val luna = Person(id = "s_luna", firstName = "Luna", lastName = "Santos", gender = "Female", birthDate = "1983-02-10", fatherId = "s_juan", motherId = "s_maria")
        val darius = Person(id = "s_darius", firstName = "Darius", lastName = "Santos", gender = "Male", birthDate = "2005-05-05", fatherId = "s_tomas", motherId = "s_luna", isVerifiedConsanguineousBirth = true)
        val treeWithLunaDarius = listOf(juan, maria, roberto, pedro, carmella, luna, tomasUnmarried, lornaUnlinked, carloClean, paoloClean, renzoClean, darius)
        val carloFatherCheck = FamilyLinkValidator.validateParentChild(tomasUnmarried, carloClean, "father", treeWithLunaDarius)
        assertTrue("Tomas must remain a 100% valid biological father of Carlo even when half-brother Darius's mother is Tomas's sister Luna: ${carloFatherCheck.errors.map { it.message }}", carloFatherCheck.isValid)
        val auditIssues = com.example.btproject2.engine.ConflictScanner().scanAll(treeWithLunaDarius)
        assertTrue(
            "Carlo/Paolo/Renzo must have ZERO false 'biological uncle' audit issues: $auditIssues",
            auditIssues.none { it.personId in setOf("s_carlo", "s_paolo", "s_renzo") }
        )

        // 12E: Zero-Overlap Bus Guard — Luna + Tomas -> Darius alongside Tomas · Unmarried · Lorna -> Carlo/Paolo/Renzo
        // MUST use a clean Tomas (↗ Gen 2) Linked Reference Card beside Luna (zero wide overlapping red bar across Carlo/Grace!)
        val layoutWithLunaDarius = TreeGridLayoutEngine.computeLayout(treeWithLunaDarius, focalPersonId = "s_tomas")
        assertZeroCardOverlaps(layoutWithLunaDarius)
        val tomasRefBesideLuna = layoutWithLunaDarius.linkedReferenceNodes.firstOrNull {
            it.originPersonId == "s_tomas" && it.anchorParentId == "s_luna"
        }
        assertNotNull(
            "When Tomas has unmarried co-parent Lorna + children pushing him away from Luna, Tomas (↗ Gen 2) Linked Ref must sit beside Luna for Darius!",
            tomasRefBesideLuna
        )
        assertTrue("Tomas Linked Ref beside Luna must be consanguineous (NSGC ══)", tomasRefBesideLuna!!.isConsanguineous)
        assertEquals(listOf("s_darius"), tomasRefBesideLuna.childIds)
        assertTrue(
            "Darius consanguineous union must bind to the clean Linked Ref beside Luna (no wide overlapping fallback red bar!)",
            layoutWithLunaDarius.consanguineousUnions.all { it.childId != "s_darius" || it.linkedRefId == tomasRefBesideLuna.refId }
        )
        assertTrue(
            "Lorna must still have ZERO clones and sit cleanly beside Tomas",
            layoutWithLunaDarius.linkedReferenceNodes.none { it.originPersonId == "s_lorna" }
        )
        assertRouterZeroOverlapInvariants(layoutWithLunaDarius, treeWithLunaDarius)
    }

    // ── Scenario 13: Merged Clan Bridge-First Dual-Fold & Strict Zero-Crossing Dual-Open Guarantee ──
    @Test
    fun scenario13_mergedClanBridgeFirstDualFold_andStrictZeroCrossingWhenBothOpen() {
        // Clan A (Reyes — 15 members including an unrelated unmarried co-parent couple inside Reyes!)
        val ernesto = Person(id = "r_ernesto", firstName = "Ernesto", lastName = "Reyes", gender = "Male", birthDate = "1932-02-10", spouseId = "r_rosa")
        val rosa = Person(id = "r_rosa", firstName = "Rosa", lastName = "Reyes", gender = "Female", birthDate = "1935-06-14", spouseId = "r_ernesto")
        val uncleArturo = Person(id = "r_arturo", firstName = "Arturo", lastName = "Reyes", gender = "Male", birthDate = "1956-04-01", fatherId = "r_ernesto", motherId = "r_rosa", spouseId = "r_elena")
        val auntElena = Person(id = "r_elena", firstName = "Elena", lastName = "Reyes", gender = "Female", birthDate = "1958-08-19", spouseId = "r_arturo")
        val cousinDante = Person(id = "r_dante", firstName = "Dante", lastName = "Reyes", gender = "Male", birthDate = "1982-09-12", fatherId = "r_arturo", motherId = "r_elena")
        // Unrelated unmarried co-parent inside Clan A — must NEVER hijack the founding bridge!
        val dantePartner = Person(id = "r_trish", firstName = "Trish", lastName = "Vega", gender = "Female", birthDate = "1984-03-11")
        val danteKid = Person(id = "r_nico", firstName = "Nico", lastName = "Reyes", gender = "Male", birthDate = "2007-11-02", fatherId = "r_dante", motherId = "r_trish")
        val ramon = Person(id = "r_ramon", firstName = "Ramon", lastName = "Reyes", gender = "Male", birthDate = "1958-05-20", fatherId = "r_ernesto", motherId = "r_rosa", spouseId = "r_lilia")
        val lilia = Person(id = "r_lilia", firstName = "Lilia", lastName = "Reyes", gender = "Female", birthDate = "1960-09-10", spouseId = "r_ramon")
        val marco = Person(id = "r_marco", firstName = "Marco", lastName = "Reyes", gender = "Male", birthDate = "1982-01-15", fatherId = "r_ramon", motherId = "r_lilia", spouseId = "r_bea")
        val bea = Person(id = "r_bea", firstName = "Bea", lastName = "Reyes", gender = "Female", birthDate = "1984-04-22", spouseId = "r_marco")
        val marcoKid = Person(id = "r_milo", firstName = "Milo", lastName = "Reyes", gender = "Male", birthDate = "2009-07-07", fatherId = "r_marco", motherId = "r_bea")
        val claraR = Person(id = "r_clara", firstName = "Clara", lastName = "Reyes", gender = "Female", birthDate = "1986-12-03", fatherId = "r_ramon", motherId = "r_lilia")

        // Founding Bridge Couple + Shared Child Z
        val leon = Person(id = "r_leon", firstName = "Leon", lastName = "Reyes", gender = "Male", birthDate = "1980-07-18", fatherId = "r_ramon", motherId = "r_lilia", spouseId = "s_carmella", maritalStatus = "Married")
        val carmella = Person(id = "s_carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1981-05-01", fatherId = "s_juan", motherId = "s_maria", spouseId = "r_leon", maritalStatus = "Married")
        val childZ = Person(id = "b_z", firstName = "Z", lastName = "Reyes", gender = "Female", birthDate = "2008-03-21", fatherId = "r_leon", motherId = "s_carmella")

        // Clan B (Santos — 12 members)
        val juanSr = Person(id = "s_juansr", firstName = "Juan Sr.", lastName = "Santos", gender = "Male", birthDate = "1929-01-09", spouseId = "s_lucia")
        val lucia = Person(id = "s_lucia", firstName = "Lucia", lastName = "Santos", gender = "Female", birthDate = "1932-03-17", spouseId = "s_juansr")
        val juan = Person(id = "s_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952-04-12", fatherId = "s_juansr", motherId = "s_lucia", spouseId = "s_maria")
        val maria = Person(id = "s_maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1955-08-20", spouseId = "s_juan")
        val roberto = Person(id = "s_roberto", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1975-03-10", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_ana")
        val ana = Person(id = "s_ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "1977-06-14", spouseId = "s_roberto")
        val robertoKid = Person(id = "s_miguel", firstName = "Miguel", lastName = "Santos", gender = "Male", birthDate = "2002-10-08", fatherId = "s_roberto", motherId = "s_ana")
        val pedro = Person(id = "s_pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1978-09-14", fatherId = "s_juan", motherId = "s_maria")
        val tomas = Person(id = "s_tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1983-01-25", fatherId = "s_juan", motherId = "s_maria")
        // Unmarried co-parent Lorna inside Santos (no parents of her own -> disconnectedIslandRoot!) must NEVER float while Santos is folded!
        val lorna = Person(id = "s_lorna", firstName = "Lorna", lastName = "Santos", gender = "Female", birthDate = "1984-06-18")
        val carlo = Person(id = "s_carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2006-07-09", fatherId = "s_tomas", motherId = "s_lorna")

        val mergedPersons = listOf(
            ernesto, rosa, uncleArturo, auntElena, cousinDante, dantePartner, danteKid,
            ramon, lilia, marco, bea, marcoKid, claraR,
            leon, carmella, childZ,
            juanSr, lucia, juan, maria, roberto, ana, robertoKid, pedro, tomas, lorna, carlo
        )
        val bridgeIds = setOf(leon.id, carmella.id)
        val reyesOuterIds = setOf("r_ernesto", "r_rosa", "r_arturo", "r_elena", "r_dante", "r_trish", "r_nico", "r_ramon", "r_lilia", "r_marco", "r_bea", "r_milo", "r_clara")
        val santosOuterIds = setOf("s_juansr", "s_lucia", "s_juan", "s_maria", "s_roberto", "s_ana", "s_miguel", "s_pedro", "s_tomas", "s_lorna", "s_carlo")

        // 13A. Initial Merged Clan Open -> EXACTLY 3 nodes (Leon ♥ Carmella → Z) with BOTH Copper & Teal folded pills!
        val initFoldedUnions = TreeGridLayoutEngine.computeInitialFoldedUnions(mergedPersons, focalPersonId = leon.id, mergedBridgePersonIds = bridgeIds)
        val initFoldedHomeClans = TreeGridLayoutEngine.computeInitialFoldedHomeClans(mergedPersons, focalPersonId = leon.id, mergedBridgePersonIds = bridgeIds)
        assertTrue("Initial Merged Clan open must auto-fold Home clan so Leon's whole family stays tucked", initFoldedHomeClans.isNotEmpty())

        val initialLayout = TreeGridLayoutEngine.computeLayout(
            persons = mergedPersons,
            unfoldedClanKeys = emptySet(),
            foldedUnionIds = initFoldedUnions,
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = leon.id,
            foldedHomeClanKeys = initFoldedHomeClans,
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        assertEquals(
            "Initial open MUST show ONLY Leon, Carmella, and their child Z (3 nodes total)!",
            setOf("r_leon", "s_carmella", "b_z"),
            initialLayout.nodes.map { it.person.id }.toSet()
        )
        val leonPillInit = initialLayout.nodeByPersonId["r_leon"]!!.clanPill
        val carmellaPillInit = initialLayout.nodeByPersonId["s_carmella"]!!.clanPill
        assertNotNull("Leon must have a folded Copper clan pill on initial open", leonPillInit)
        assertNotNull("Carmella must have a folded Teal clan pill on initial open", carmellaPillInit)
        assertFalse("Leon's clan pill starts folded", leonPillInit!!.isUnfolded)
        assertFalse("Carmella's clan pill starts folded", carmellaPillInit!!.isUnfolded)
        assertEquals("Leon's pill sits on LEFT (Copper)", TreeGridLayoutEngine.WingSide.LEFT, leonPillInit.attachSide)
        assertEquals("Carmella's pill sits on RIGHT (Teal)", TreeGridLayoutEngine.WingSide.RIGHT, carmellaPillInit.attachSide)
        assertEquals("Reyes", leonPillInit.surname)
        assertEquals("Santos", carmellaPillInit.surname)
        assertTrue("No dashed highlight box while both clans are folded", initialLayout.clanBoxes.isEmpty())
        assertEquals("Connected Clans strip lists both Reyes & Santos closed", 2, initialLayout.connectedClans.size)
        assertTrue("Both connected clans start closed", initialLayout.connectedClans.all { !it.isOpen })
        assertZeroCardOverlaps(initialLayout)
        assertRouterZeroOverlapInvariants(initialLayout, mergedPersons)

        val santosClanKey = carmellaPillInit.clanKey

        // 13B. Open ONLY Carmella's Santos Tree -> Leon's family stays folded, Santos opens cleanly on RIGHT!
        val onlySantosOpen = TreeGridLayoutEngine.computeLayout(
            persons = mergedPersons,
            unfoldedClanKeys = setOf(santosClanKey),
            foldedUnionIds = initFoldedUnions,
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(santosClanKey to 1),
            focalPersonId = leon.id,
            foldedHomeClanKeys = initFoldedHomeClans,
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        assertTrue("Leon's outer family remains folded when only Santos is opened", onlySantosOpen.nodes.none { it.person.id in reyesOuterIds })
        assertTrue("Santos parents Juan & Maria open cleanly", onlySantosOpen.nodeByPersonId.containsKey("s_juan") && onlySantosOpen.nodeByPersonId.containsKey("s_maria"))
        assertEquals(1, onlySantosOpen.clanBoxes.size)
        assertEquals(TreeGridLayoutEngine.WingSide.RIGHT, onlySantosOpen.clanBoxes.first().attachSide)
        assertZeroCardOverlaps(onlySantosOpen)
        assertRouterZeroOverlapInvariants(onlySantosOpen, mergedPersons)

        // 13C. Open ONLY Leon's Reyes Tree -> Santos stays folded, Reyes opens cleanly on LEFT inside Copper box!
        val onlyReyesOpen = TreeGridLayoutEngine.computeLayout(
            persons = mergedPersons,
            unfoldedClanKeys = emptySet(),
            foldedUnionIds = initFoldedUnions,
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = leon.id,
            foldedHomeClanKeys = emptySet(),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        assertTrue("Santos outer family remains folded when only Reyes is opened", onlyReyesOpen.nodes.none { it.person.id in santosOuterIds })
        assertTrue("Reyes parents Ramon & Lilia open cleanly", onlyReyesOpen.nodeByPersonId.containsKey("r_ramon") && onlyReyesOpen.nodeByPersonId.containsKey("r_lilia"))
        assertEquals("Copper box wraps unfolded Reyes side", 1, onlyReyesOpen.clanBoxes.size)
        val reyesBoxOnly = onlyReyesOpen.clanBoxes.first()
        assertEquals(TreeGridLayoutEngine.WingSide.LEFT, reyesBoxOnly.attachSide)
        assertTrue("Leon's pill switches to isUnfolded = true (− Fold)", onlyReyesOpen.nodeByPersonId["r_leon"]!!.clanPill?.isUnfolded == true)
        assertTrue("Copper box stops cleanly at Leon (never swallows Carmella!)", reyesBoxOnly.maxColSlot <= onlyReyesOpen.nodeByPersonId["r_leon"]!!.colSlot + 0.01f)
        assertZeroCardOverlaps(onlyReyesOpen)
        assertRouterZeroOverlapInvariants(onlyReyesOpen, mergedPersons)

        // 13D. BOTH Clans Open Simultaneously (Paginated AND Full-Expanded!) -> ZERO crossing / ZERO overlap!
        for (fullExpand in listOf(false, true)) {
            val bothOpen = TreeGridLayoutEngine.computeLayout(
                persons = mergedPersons,
                unfoldedClanKeys = setOf(santosClanKey),
                foldedUnionIds = if (fullExpand) emptySet() else initFoldedUnions,
                autoCollapseUnclaimedInLaws = true,
                paginateUnfoldedClans = true,
                clanGenDepthByKey = mapOf(santosClanKey to if (fullExpand) 3 else 2),
                focalPersonId = leon.id,
                foldedHomeClanKeys = emptySet(),
                fullExpandedClanKeys = if (fullExpand) setOf(santosClanKey) else emptySet(),
                enableMergedClanFolding = true,
                mergedBridgePersonIds = bridgeIds,
                showHomeClanBoxWhenOpen = true
            )
            val leonCol = bothOpen.nodeByPersonId["r_leon"]!!.colSlot
            val carmellaCol = bothOpen.nodeByPersonId["s_carmella"]!!.colSlot
            assertTrue("Leon sits strictly left of Carmella (fullExpand=$fullExpand)", leonCol + 0.9f <= carmellaCol)

            // Every visible Reyes member stays strictly <= col(Leon)!
            bothOpen.nodes.filter { it.person.id in reyesOuterIds }.forEach { rn ->
                assertTrue(
                    "Reyes relative ${rn.person.firstName} (col=${rn.colSlot}) must NOT cross past Leon (col=$leonCol) when both clans are open (fullExpand=$fullExpand)!",
                    rn.colSlot <= leonCol + 0.01f
                )
            }
            // Every visible Santos member stays strictly >= col(Carmella)!
            bothOpen.nodes.filter { it.person.id in santosOuterIds }.forEach { sn ->
                assertTrue(
                    "Santos relative ${sn.person.firstName} (col=${sn.colSlot}) must NOT cross left of Carmella (col=$carmellaCol) when both clans are open (fullExpand=$fullExpand)!",
                    sn.colSlot >= carmellaCol - 0.01f
                )
            }

            // Both Copper (LEFT) & Teal (RIGHT) highlight boxes exist and are 100% disjoint!
            val leftBox = bothOpen.clanBoxes.firstOrNull { it.attachSide == TreeGridLayoutEngine.WingSide.LEFT }
            val rightBox = bothOpen.clanBoxes.firstOrNull { it.attachSide == TreeGridLayoutEngine.WingSide.RIGHT }
            assertNotNull("Copper LEFT box must exist when both clans are open (fullExpand=$fullExpand)", leftBox)
            assertNotNull("Teal RIGHT box must exist when both clans are open (fullExpand=$fullExpand)", rightBox)
            assertTrue(
                "Copper box maxCol (${leftBox!!.maxColSlot}) must stay strictly left of Teal box minCol (${rightBox!!.minColSlot}) (fullExpand=$fullExpand)",
                leftBox.maxColSlot + 0.9f <= rightBox.minColSlot
            )
            assertZeroCardOverlaps(bothOpen)
            assertRouterZeroOverlapInvariants(bothOpen, mergedPersons)
        }

        // 13E. Search / Focus Auto-Reveal Behavior!
        val focusZ = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = mergedPersons,
            targetPersonId = "b_z",
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = initFoldedUnions,
            focalPersonId = leon.id,
            currentFoldedHomeClans = initFoldedHomeClans,
            mergedBridgePersonIds = bridgeIds
        )
        assertEquals("Focusing child Z must keep Home clan folded (never blows open Reyes!)", initFoldedHomeClans, focusZ.foldedHomeClans)

        val revealMarco = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = mergedPersons,
            targetPersonId = "r_marco",
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = initFoldedUnions,
            focalPersonId = leon.id,
            currentFoldedHomeClans = initFoldedHomeClans,
            mergedBridgePersonIds = bridgeIds
        )
        assertTrue("Searching Marco Reyes automatically unfolds Home clan", revealMarco.foldedHomeClans.isEmpty())
        assertTrue("Searching Marco Reyes leaves Santos folded", revealMarco.unfoldedClans.isEmpty())

        val revealTomas = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = mergedPersons,
            targetPersonId = "s_tomas",
            currentUnfoldedClans = emptySet(),
            currentFoldedUnions = initFoldedUnions,
            focalPersonId = leon.id,
            currentFoldedHomeClans = initFoldedHomeClans,
            mergedBridgePersonIds = bridgeIds
        )
        assertTrue("Searching Tomas Santos automatically unfolds Santos", santosClanKey in revealTomas.unfoldedClans)
        assertEquals("Searching Tomas Santos leaves Reyes folded", initFoldedHomeClans, revealTomas.foldedHomeClans)

        // 13F. Only-Child Chain Stress Guard (Uncle Arturo beside Ramon ♥ Lilia -> ONLY child Leon ♥ Carmella <- ONLY child of Juan ♥ Maria)
        val onlyChildMerged = listOf(
            ernesto, rosa, uncleArturo, auntElena,
            ramon, lilia,
            leon, carmella, childZ,
            juanSr, lucia, juan, maria
        )
        val onlyChildSantosKey = TreeGridLayoutEngine.computeLayout(
            persons = onlyChildMerged,
            autoCollapseUnclaimedInLaws = true,
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds
        ).nodeByPersonId["s_carmella"]!!.clanPill!!.clanKey

        val onlyChildBothOpen = TreeGridLayoutEngine.computeLayout(
            persons = onlyChildMerged,
            unfoldedClanKeys = setOf(onlyChildSantosKey),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(onlyChildSantosKey to 2),
            focalPersonId = leon.id,
            foldedHomeClanKeys = emptySet(),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        val ocLeonCol = onlyChildBothOpen.nodeByPersonId["r_leon"]!!.colSlot
        val ocCarmellaCol = onlyChildBothOpen.nodeByPersonId["s_carmella"]!!.colSlot
        assertTrue(
            "Only-child Ramon & Lilia must NOT cross past Leon (ramon=${onlyChildBothOpen.nodeByPersonId["r_ramon"]!!.colSlot}, lilia=${onlyChildBothOpen.nodeByPersonId["r_lilia"]!!.colSlot}, leon=$ocLeonCol)",
            onlyChildBothOpen.nodeByPersonId["r_lilia"]!!.colSlot <= ocLeonCol + 0.01f
        )
        assertTrue(
            "Only-child Juan & Maria must NOT cross left of Carmella (juan=${onlyChildBothOpen.nodeByPersonId["s_juan"]!!.colSlot}, carmella=$ocCarmellaCol)",
            onlyChildBothOpen.nodeByPersonId["s_juan"]!!.colSlot >= ocCarmellaCol - 0.01f
        )
        assertZeroCardOverlaps(onlyChildBothOpen)
        assertRouterZeroOverlapInvariants(onlyChildBothOpen, onlyChildMerged)

        // 13G. Live Santos-Cremen Mirror Guard: focal = Carmella (so Santos is RIGHT Home Clan WITH unmarried
        // co-parent Grace on Gen 1, and Cremen is LEFT In-Law Clan) -> when BOTH clans open simultaneously,
        // Juanito ♥ Ma. Patricia (Cremen) and Grace + Juan ♥ Maria (Santos) MUST stay 100% disjoint with
        // ZERO interleaved/split couples and ZERO overlapping highlight boxes!
        val graceOnGen1 = Person(id = "s_grace_g1", firstName = "Grace", lastName = "Santos", gender = "Female", birthDate = "2002-01-01")
        val nozelOfJuanGrace = Person(id = "s_nozel_g2", firstName = "Nozel", lastName = "Santos", gender = "Male", birthDate = "2020-01-01", fatherId = "s_juan", motherId = "s_grace_g1")
        val santosCremenMirror = listOf(
            // Cremen Clan (Left)
            ramon, lilia, marco, claraR, leon,
            // Bridge
            carmella, childZ,
            // Santos Clan (Right, with Juan having unmarried co-parent Grace on Gen 1!)
            juan, maria, graceOnGen1, nozelOfJuanGrace, roberto, ana, pedro, tomas, lorna, carlo
        )
        val mirrorInitHome = TreeGridLayoutEngine.computeInitialFoldedHomeClans(santosCremenMirror, focalPersonId = carmella.id, mergedBridgePersonIds = bridgeIds)
        val mirrorInitLayout = TreeGridLayoutEngine.computeLayout(
            persons = santosCremenMirror,
            unfoldedClanKeys = emptySet(),
            foldedUnionIds = TreeGridLayoutEngine.computeInitialFoldedUnions(santosCremenMirror, focalPersonId = carmella.id, mergedBridgePersonIds = bridgeIds),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = carmella.id,
            foldedHomeClanKeys = mirrorInitHome,
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        assertEquals(
            "Mirror initial open with focal=Carmella MUST still show ONLY Leon, Carmella, Z (zero floating Lorna/Grace!)",
            setOf("r_leon", "s_carmella", "b_z"),
            mirrorInitLayout.nodes.map { it.person.id }.toSet()
        )
        val cremenInLawKey = mirrorInitLayout.nodeByPersonId["r_leon"]!!.clanPill!!.clanKey
        val mirrorBothOpen = TreeGridLayoutEngine.computeLayout(
            persons = santosCremenMirror,
            unfoldedClanKeys = setOf(cremenInLawKey),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            clanGenDepthByKey = mapOf(cremenInLawKey to 1),
            focalPersonId = carmella.id,
            foldedHomeClanKeys = emptySet(),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        val mLeonCol = mirrorBothOpen.nodeByPersonId["r_leon"]!!.colSlot
        val mCarmellaCol = mirrorBothOpen.nodeByPersonId["s_carmella"]!!.colSlot
        val mRamonCol = mirrorBothOpen.nodeByPersonId["r_ramon"]!!.colSlot
        val mLiliaCol = mirrorBothOpen.nodeByPersonId["r_lilia"]!!.colSlot
        val mJuanCol = mirrorBothOpen.nodeByPersonId["s_juan"]!!.colSlot
        val mMariaCol = mirrorBothOpen.nodeByPersonId["s_maria"]!!.colSlot
        assertTrue("Ramon ♥ Lilia (Cremen) must stay intact and adjacent (diff=1.0, actual=${mLiliaCol - mRamonCol})", kotlin.math.abs((mLiliaCol - mRamonCol) - 1.0f) < 0.05f)
        assertTrue("Juan ♥ Maria (Santos) must stay intact and adjacent (diff=1.0, actual=${mMariaCol - mJuanCol})", kotlin.math.abs((mMariaCol - mJuanCol) - 1.0f) < 0.05f)
        assertTrue("Cremen parents (max=$mLiliaCol) must stay strictly <= Leon ($mLeonCol)", mLiliaCol <= mLeonCol + 0.01f)
        assertTrue("Santos parents (min=$mJuanCol) must stay strictly >= Carmella ($mCarmellaCol)", mJuanCol >= mCarmellaCol - 0.01f)
        val mLeftBox = mirrorBothOpen.clanBoxes.firstOrNull { it.attachSide == TreeGridLayoutEngine.WingSide.LEFT }
        val mRightBox = mirrorBothOpen.clanBoxes.firstOrNull { it.attachSide == TreeGridLayoutEngine.WingSide.RIGHT }
        assertNotNull("Copper LEFT Cremen box exists", mLeftBox)
        assertNotNull("Teal RIGHT Santos box exists", mRightBox)
        assertTrue("Copper box (${mLeftBox!!.maxColSlot}) strictly disjoint from Teal box (${mRightBox!!.minColSlot})", mLeftBox.maxColSlot + 0.9f <= mRightBox.minColSlot)
        assertZeroCardOverlaps(mirrorBothOpen)
        assertRouterZeroOverlapInvariants(mirrorBothOpen, santosCremenMirror)

        // 13H. Cremen +20 More Full-Expand Leak Guard: when focal = Carmella (Santos folded, Cremen LEFT In-Law
        // Clan full-expanded), internal unmarried co-parents inside Cremen (Ferdinand · Imelda, Sharon · Agustine,
        // Gabriel · Ceryl, Warren · Krisha) MUST pair directly beside their Cremen partners INSIDE the Copper box
        // with ZERO floating Linked clones and ZERO nodes ever leaking to the right of Carmella!
        val ferdinand = Person(id = "c_ferd", firstName = "Ferdinand", lastName = "Cremen", gender = "Male", birthDate = "1974-01-10", fatherId = "r_ramon", motherId = "r_lilia")
        val imelda = Person(id = "c_imelda", firstName = "Imelda", lastName = "Cremen", gender = "Female", birthDate = "1975-03-14")
        val gabriel = Person(id = "c_gab", firstName = "Gabriel", lastName = "Cremen", gender = "Male", birthDate = "1996-05-05", fatherId = "c_ferd", motherId = "c_imelda")
        val ceryl = Person(id = "c_ceryl", firstName = "Ceryl", lastName = "Cremen", gender = "Female", birthDate = "1997-07-07")
        val patriciaKid = Person(id = "c_pat", firstName = "Patricia", lastName = "Cremen", gender = "Female", birthDate = "2020-02-02", fatherId = "c_gab", motherId = "c_ceryl")
        val anneAdopted = Person(id = "c_anne", firstName = "Anne", lastName = "Cremen", gender = "Female", birthDate = "2019-08-08", adoptiveFatherId = "c_gab", adoptiveMotherId = "c_ceryl")
        val warren = Person(id = "c_warren", firstName = "Warren", lastName = "Cremen", gender = "Male", birthDate = "1999-09-09", fatherId = "c_ferd", motherId = "c_imelda")
        val krisha = Person(id = "c_krisha", firstName = "Krisha", lastName = "Cremen", gender = "Female", birthDate = "2000-01-01")
        val minobeKid = Person(id = "c_minobe", firstName = "Minobe", lastName = "Cremen", gender = "Female", birthDate = "2023-03-03", fatherId = "c_warren", motherId = "c_krisha")
        val sharon = Person(id = "c_sharon", firstName = "Sharon", lastName = "Cremen", gender = "Female", birthDate = "1976-04-04", fatherId = "r_ramon", motherId = "r_lilia")
        val agustine = Person(id = "c_agus", firstName = "Agustine", lastName = "Reyes", gender = "Male", birthDate = "1975-06-06")
        val juanCarlos = Person(id = "c_jc", firstName = "Juan Carlos", lastName = "Cremen", gender = "Male", birthDate = "1998-08-08", fatherId = "c_agus", motherId = "c_sharon")

        // Add extra Santos descendants so Santos (>22 members) is HomeClan and Cremen (~17 members) is truly the
        // LEFT In-Law Clan — an exact mirror of live "Santos – Cremen Clan"!
        val extraSantosKids = (1..12).map { i ->
            Person(
                id = "s_extra_$i",
                firstName = "SantosKid$i",
                lastName = "Santos",
                gender = if (i % 2 == 0) "Female" else "Male",
                birthDate = "${2000 + i}-05-01",
                fatherId = "s_pedro"
            )
        }
        val cremenLeakTree = santosCremenMirror + extraSantosKids + listOf(
            ferdinand, imelda, gabriel, ceryl, patriciaKid, anneAdopted, warren, krisha, minobeKid,
            sharon, agustine, juanCarlos
        )
        val leakInitHome = TreeGridLayoutEngine.computeInitialFoldedHomeClans(cremenLeakTree, focalPersonId = carmella.id, mergedBridgePersonIds = bridgeIds)
        val leakInit = TreeGridLayoutEngine.computeLayout(
            persons = cremenLeakTree,
            unfoldedClanKeys = emptySet(),
            foldedUnionIds = TreeGridLayoutEngine.computeInitialFoldedUnions(cremenLeakTree, focalPersonId = carmella.id, mergedBridgePersonIds = bridgeIds),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = carmella.id,
            foldedHomeClanKeys = leakInitHome,
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        assertEquals(
            "Initial open with rich Cremen co-parents MUST still show ONLY Leon, Carmella, Z!",
            setOf("r_leon", "s_carmella", "b_z"),
            leakInit.nodes.map { it.person.id }.toSet()
        )
        val leonLeakPill = leakInit.nodeByPersonId["r_leon"]!!.clanPill!!
        assertFalse("Cremen must be the LEFT In-Law Clan (matching live Santos-Cremen Clan)", leonLeakPill.isHomeClan)
        val leakCremenKey = leonLeakPill.clanKey
        val cremenFullOnly = TreeGridLayoutEngine.computeLayout(
            persons = cremenLeakTree,
            unfoldedClanKeys = setOf(leakCremenKey),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = carmella.id,
            foldedHomeClanKeys = leakInitHome,
            fullExpandedClanKeys = setOf(leakCremenKey),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        val leakLeonCol = cremenFullOnly.nodeByPersonId["r_leon"]!!.colSlot
        val leakCarmellaCol = cremenFullOnly.nodeByPersonId["s_carmella"]!!.colSlot
        val coParentIds = listOf("c_imelda", "c_ceryl", "c_krisha", "c_agus")
        coParentIds.forEach { cpId ->
            val cpNode = cremenFullOnly.nodeByPersonId[cpId]
            assertNotNull("Promoted Cremen co-parent $cpId must be visible when Cremen is full-expanded", cpNode)
            assertTrue(
                "Cremen co-parent $cpId (col=${cpNode!!.colSlot}) must stay strictly <= Leon ($leakLeonCol) and NEVER leak past Carmella ($leakCarmellaCol)!",
                cpNode.colSlot <= leakLeonCol + 0.01f
            )
            assertTrue(
                "Cremen co-parent $cpId must pair cleanly side-by-side (ZERO redundant Linked clone!)",
                cremenFullOnly.linkedReferenceNodes.none { it.originPersonId == cpId }
            )
        }
        assertTrue(
            "ZERO nodes may appear to the right of Carmella while Santos is folded!",
            cremenFullOnly.nodes.all { it.colSlot <= leakCarmellaCol + 0.01f }
        )
        assertEquals("Only Copper Cremen box exists while Santos is folded", 1, cremenFullOnly.clanBoxes.size)
        assertTrue("Copper Cremen box stays strictly <= Leon", cremenFullOnly.clanBoxes.first().maxColSlot <= leakLeonCol + 0.01f)
        assertZeroCardOverlaps(cremenFullOnly)
        assertRouterZeroOverlapInvariants(cremenFullOnly, cremenLeakTree)

        // Now open BOTH Full-Expanded Cremen AND Santos simultaneously -> ZERO overlaps, ZERO leaks, ZERO crossings!
        val bothFullOpen = TreeGridLayoutEngine.computeLayout(
            persons = cremenLeakTree,
            unfoldedClanKeys = setOf(leakCremenKey),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = carmella.id,
            foldedHomeClanKeys = emptySet(),
            fullExpandedClanKeys = setOf(leakCremenKey),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        val bfLeonCol = bothFullOpen.nodeByPersonId["r_leon"]!!.colSlot
        val bfCarmellaCol = bothFullOpen.nodeByPersonId["s_carmella"]!!.colSlot
        coParentIds.forEach { cpId ->
            assertTrue(
                "In dual full-open, Cremen co-parent $cpId must remain strictly <= Leon ($bfLeonCol)",
                bothFullOpen.nodeByPersonId[cpId]!!.colSlot <= bfLeonCol + 0.01f
            )
        }
        val bfLeft = bothFullOpen.clanBoxes.first { it.attachSide == TreeGridLayoutEngine.WingSide.LEFT }
        val bfRight = bothFullOpen.clanBoxes.first { it.attachSide == TreeGridLayoutEngine.WingSide.RIGHT }
        assertTrue("Dual full-open Copper & Teal boxes remain 100% disjoint", bfLeft.maxColSlot + 0.9f <= bfRight.minColSlot)
        assertZeroCardOverlaps(bothFullOpen)
        assertRouterZeroOverlapInvariants(bothFullOpen, cremenLeakTree)

        // 13I. Single-Side Santos-Only Symmetry & Clean Shared-Child Center Channel:
        // When ONLY Santos is open (Cremen folded!), Grace & Nozel MUST stay strictly >= Carmella so Leon
        // and his Copper "Open Cremen Tree" pill NEVER get swallowed inside the Teal Santos box, AND the
        // founding bridge couple (Leon ♥ Carmella) keeps >= 1.50 slots so child Z/Louiss sits cleanly in
        // open air between both clan borders!
        val santosOnlyOpen = TreeGridLayoutEngine.computeLayout(
            persons = cremenLeakTree,
            unfoldedClanKeys = emptySet(),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = carmella.id,
            foldedHomeClanKeys = emptySet(),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        val soLeonCol = santosOnlyOpen.nodeByPersonId["r_leon"]!!.colSlot
        val soCarmellaCol = santosOnlyOpen.nodeByPersonId["s_carmella"]!!.colSlot
        val soChildZCol = santosOnlyOpen.nodeByPersonId["b_z"]!!.colSlot
        val soGraceCol = santosOnlyOpen.nodeByPersonId["s_grace_g1"]!!.colSlot
        val soNozelCol = santosOnlyOpen.nodeByPersonId["s_nozel_g2"]!!.colSlot
        val santosOnlyBox = santosOnlyOpen.clanBoxes.single()
        assertEquals("Only Teal RIGHT Santos box exists while Cremen is folded", TreeGridLayoutEngine.WingSide.RIGHT, santosOnlyBox.attachSide)
        assertTrue(
            "Teal Santos box minCol (${santosOnlyBox.minColSlot}) must start strictly at/right of Carmella ($soCarmellaCol) — NEVER swallowing Leon ($soLeonCol)!",
            santosOnlyBox.minColSlot >= soCarmellaCol - 0.01f && soLeonCol + 1.45f <= santosOnlyBox.minColSlot
        )
        assertTrue("Grace stays strictly >= Carmella ($soGraceCol >= $soCarmellaCol)", soGraceCol >= soCarmellaCol - 0.01f)
        assertTrue("Nozel sits strictly right of Carmella ($soNozelCol >= ${soCarmellaCol + 0.99f})", soNozelCol >= soCarmellaCol + 0.95f)
        assertTrue("Founding bridge couple keeps clean 1.50-slot center channel (${soCarmellaCol - soLeonCol})", (soCarmellaCol - soLeonCol) >= 1.48f)
        assertTrue(
            "Shared child Z/Louiss sits centered cleanly between Leon & Carmella (col=$soChildZCol, mid=${(soLeonCol + soCarmellaCol) / 2f})",
            kotlin.math.abs(soChildZCol - (soLeonCol + soCarmellaCol) / 2f) < 0.08f
        )
        assertZeroCardOverlaps(santosOnlyOpen)
        assertRouterZeroOverlapInvariants(santosOnlyOpen, cremenLeakTree)
    }

    @Test
    fun scenario14_mergedClanInLawSantosDirectionD_noStrandedGrace_freeOuterWingNozel_andZeroCrossing() {
        fun p(
            id: String,
            firstName: String,
            gender: String,
            birthDate: String,
            fatherId: String? = null,
            motherId: String? = null,
            spouseId: String? = null,
            consang: Boolean = false
        ): Person = Person(
            id = id,
            firstName = firstName,
            lastName = if (id.startsWith("c_")) "Cremen" else "Santos",
            gender = gender,
            birthDate = birthDate,
            fatherId = fatherId,
            motherId = motherId,
            spouseId = spouseId,
            isVerifiedConsanguineousBirth = consang
        )
        // Exact mirror of user's live Cremen (Primary) + Santos (Connected In-Law Clan) Merged Space:
        // Leon Cremen ♥ Carmella Santos bridges Cremen (left) and Santos (right).
        // Inside Santos: Juan ♥ Maria -> Carmella, Roberto, Pedro, Tomas (· Lorna -> Carlo, Renzo, Paolo), Luna (══ Tomas -> Darius).
        // Carlo ♥ Grace (Gen 3), AND Juan + Grace -> Nozel (0%-blood Non-Marital Art. 38).
        val ramon = p("c_ramon", "Ramon", "Male", "1955", spouseId = "c_lilia")
        val lilia = p("c_lilia", "Lilia", "Female", "1957", spouseId = "c_ramon")
        val leon = p("c_leon", "Leon", "Male", "1982", fatherId = "c_ramon", motherId = "c_lilia", spouseId = "s_carmella")

        val juan = p("s_juan", "Juan", "Male", "1952", spouseId = "s_maria")
        val maria = p("s_maria", "Maria", "Female", "1954", spouseId = "s_juan")
        val carmella = p("s_carmella", "Carmella", "Female", "1983", fatherId = "s_juan", motherId = "s_maria", spouseId = "c_leon")
        val roberto = p("s_roberto", "Roberto", "Male", "1975", fatherId = "s_juan", motherId = "s_maria")
        val pedro = p("s_pedro", "Pedro", "Male", "1977", fatherId = "s_juan", motherId = "s_maria")
        val tomas = p("s_tomas", "Tomas", "Male", "1979", fatherId = "s_juan", motherId = "s_maria")
        val lorna = p("s_lorna", "Lorna", "Female", "1980")
        val luna = p("s_luna", "Luna", "Female", "1981", fatherId = "s_juan", motherId = "s_maria")
        val carlo = p("s_carlo", "Carlo", "Male", "2000", fatherId = "s_tomas", motherId = "s_lorna", spouseId = "s_grace")
        val renzo = p("s_renzo", "Renzo", "Male", "2002", fatherId = "s_tomas", motherId = "s_lorna")
        val paolo = p("s_paolo", "Paolo", "Male", "2004", fatherId = "s_tomas", motherId = "s_lorna")
        val darius = p("s_darius", "Darius", "Male", "2005", fatherId = "s_tomas", motherId = "s_luna", consang = true)
        val grace = p("s_grace", "Grace", "Female", "1998", spouseId = "s_carlo")
        val nozel = p("s_nozel", "Nozel", "Male", "2024", fatherId = "s_juan", motherId = "s_grace", consang = true)
        val louiss = p("b_louiss", "Louiss", "Male", "2006", fatherId = "c_leon", motherId = "s_carmella")

        val persons = listOf(
            ramon, lilia, leon,
            juan, maria, carmella, roberto, pedro, tomas, lorna, luna,
            carlo, renzo, paolo, darius, grace, nozel, louiss
        )
        val bridgeIds = setOf("c_leon", "s_carmella")

        // 1. Folded Santos (only Cremen visible; focal = ramon so Cremen is Primary and Santos is the Connected In-Law Clan!)
        val foldedLayout = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            unfoldedClanKeys = emptySet(),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = ramon.id,
            foldedHomeClanKeys = emptySet(),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )
        assertFalse("Grace must NOT leak out while Santos is folded", foldedLayout.nodeByPersonId.containsKey("s_grace"))
        val santosClanKey = foldedLayout.nodeByPersonId["s_carmella"]?.clanPill?.clanKey
            ?: error("Carmella must carry the Santos clan unfold pill")

        // 2. Full-Expanded Santos inside Merged Space ->
        //    (a) Grace is promoted cleanly beside Juan (unmarriedCoParentUnion with single solid red line, NOT Pedigree Collapse!)
        //    (b) ZERO same-row duplicate Linked Reference card of Grace beside Juan; ONLY 1 Linked Ref of Grace beside Carlo!
        //    (c) Free-Outer-Wing orientation: [Maria ♥ Juan] --red-- [Grace] puts Nozel strictly RIGHT of Luna (0 crossings with Juan ♥ Maria!)
        //    (d) Grace and Nozel stay strictly inside the Santos rectangular clan box!
        val fullOpen = TreeGridLayoutEngine.computeLayout(
            persons = persons,
            unfoldedClanKeys = setOf(santosClanKey),
            foldedUnionIds = emptySet(),
            autoCollapseUnclaimedInLaws = true,
            paginateUnfoldedClans = true,
            focalPersonId = ramon.id,
            foldedHomeClanKeys = emptySet(),
            fullExpandedClanKeys = setOf(santosClanKey),
            enableMergedClanFolding = true,
            mergedBridgePersonIds = bridgeIds,
            showHomeClanBoxWhenOpen = true
        )

        val juanGraceUnion = fullOpen.unmarriedCoParentUnions.firstOrNull {
            setOf(it.fatherId, it.motherId) == setOf("s_juan", "s_grace")
        }
        assertNotNull("Grace MUST be promoted directly beside Juan inside the Santos in-law clan", juanGraceUnion)
        assertTrue("Juan + Grace -> Nozel must be flagged prohibited Art. 38", juanGraceUnion!!.isProhibitedConsanguineous)
        assertFalse("0%-blood Juan + Grace -> Nozel must NOT be Pedigree Collapse (single red line!)", juanGraceUnion.isPedigreeCollapse)

        val graceRefs = fullOpen.linkedReferenceNodes.filter { it.originPersonId == "s_grace" }
        assertEquals("Grace must have EXACTLY 1 Linked Reference card (beside Carlo in Gen 3 — zero same-row clone beside Juan!)", 1, graceRefs.size)
        assertEquals("s_carlo", graceRefs.single().anchorParentId)

        val mariaCol = fullOpen.nodeByPersonId["s_maria"]!!.colSlot
        val juanCol = fullOpen.nodeByPersonId["s_juan"]!!.colSlot
        val graceCol = fullOpen.nodeByPersonId["s_grace"]!!.colSlot
        val lunaCol = fullOpen.nodeByPersonId["s_luna"]!!.colSlot
        val nozelCol = fullOpen.nodeByPersonId["s_nozel"]!!.colSlot

        assertTrue(
            "Free-outer-wing flip must orient [Maria ($mariaCol) ♥ Juan ($juanCol) —red— Grace ($graceCol)] away from Carmella's left bridge!",
            mariaCol < juanCol && juanCol < graceCol
        )
        assertTrue(
            "Nozel ($nozelCol) must sit strictly RIGHT of Luna ($lunaCol) — outside Juan ♥ Maria's biological sibling bar (zero crossing!)",
            nozelCol > lunaCol + 0.9f
        )

        val santosBox = fullOpen.clanBoxes.first { it.attachSide == TreeGridLayoutEngine.WingSide.RIGHT }
        assertTrue("Grace ($graceCol) must stay inside Santos box [${santosBox.minColSlot}..${santosBox.maxColSlot}]", graceCol in santosBox.minColSlot..santosBox.maxColSlot)
        assertTrue("Nozel ($nozelCol) must stay inside Santos box [${santosBox.minColSlot}..${santosBox.maxColSlot}]", nozelCol in santosBox.minColSlot..santosBox.maxColSlot)

        // Verify Luna ══ Tomas -> Darius stays true Pedigree Collapse (double red lines!)
        val tomasLunaRef = fullOpen.linkedReferenceNodes.firstOrNull {
            setOf(it.originPersonId, it.anchorParentId) == setOf("s_tomas", "s_luna")
        }
        val dariusConsang = fullOpen.consanguineousUnions.firstOrNull { it.childId == "s_darius" }
        assertTrue(
            "Blood siblings Luna ══ Tomas -> Darius MUST keep isPedigreeCollapse = true (double red lines!)",
            (tomasLunaRef != null && tomasLunaRef.isPedigreeCollapse) || (dariusConsang != null && dariusConsang.isPedigreeCollapse)
        )

        assertZeroCardOverlaps(fullOpen)
        assertRouterZeroOverlapInvariants(fullOpen, persons)
    }
}
