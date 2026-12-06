package com.example.btproject2

import com.example.btproject2.engine.BloodlineStateEngine
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.models.BugarinClanData
import com.example.btproject2.models.Person
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class BloodlineStateEngineTest {

    private val tracer = BloodlineTracer()

    @Test
    fun `trap1_fullFirstCousinsWithGreatGrandparent_noDoubleCountingExact12Point5Percent`() {
        val ggf = Person(id = "ggf", firstName = "Carlos", lastName = "Morales", gender = "Male")
        val gf = Person(id = "gf", firstName = "Fernando", lastName = "Morales", gender = "Male", fatherId = "ggf", spouseId = "gm")
        val gm = Person(id = "gm", firstName = "Remedios", lastName = "Vega", gender = "Female", spouseId = "gf")

        val dadA = Person(id = "dadA", firstName = "Danilo", lastName = "Morales", gender = "Male", fatherId = "gf", motherId = "gm")
        val uncleB = Person(id = "uncleB", firstName = "Eduardo", lastName = "Morales", gender = "Male", fatherId = "gf", motherId = "gm")

        val cousinA = Person(id = "cA", firstName = "Gabriel", lastName = "Morales", gender = "Male", fatherId = "dadA")
        val cousinB = Person(id = "cB", firstName = "Paolo", lastName = "Morales", gender = "Male", fatherId = "uncleB")

        val map = listOf(ggf, gf, gm, dadA, uncleB, cousinA, cousinB).associateBy { it.id }
        val result = tracer.trace("cA", "cB", map)

        assertTrue(result.isRelated)
        assertTrue(result.isBiologicalBloodRelated)
        assertEquals(4, result.degreeOfConsanguinity)
        assertEquals("First Cousins", result.relationshipType)
        assertEquals(12.5, result.sharedBloodPercentage, 0.01)
        assertEquals(2, result.allBloodlineRoutes.size)
        assertEquals(100, result.confidenceScore)
        assertTrue(result.inspectedNodes.isNotEmpty())
    }

    @Test
    fun `multiPath_doubleFirstCousins_exact25Percent_and_mixedCousins_15Point63Percent`() {
        // Double First Cousins (two brothers marry two sisters) -> 4 independent paths = 25.0%
        val pGF = Person(id = "pGF", firstName = "Jose", gender = "Male", spouseId = "pGM")
        val pGM = Person(id = "pGM", firstName = "Rosa", gender = "Female", spouseId = "pGF")
        val mGF = Person(id = "mGF", firstName = "Pedro", gender = "Male", spouseId = "mGM")
        val mGM = Person(id = "mGM", firstName = "Elena", gender = "Female", spouseId = "mGF")

        val bro1 = Person(id = "bro1", firstName = "Art", gender = "Male", fatherId = "pGF", motherId = "pGM", spouseId = "sis1")
        val bro2 = Person(id = "bro2", firstName = "Ben", gender = "Male", fatherId = "pGF", motherId = "pGM", spouseId = "sis2")
        val sis1 = Person(id = "sis1", firstName = "Ana", gender = "Female", fatherId = "mGF", motherId = "mGM", spouseId = "bro1")
        val sis2 = Person(id = "sis2", firstName = "Bea", gender = "Female", fatherId = "mGF", motherId = "mGM", spouseId = "bro2")

        val kidA = Person(id = "kidA", firstName = "Carlo", gender = "Male", fatherId = "bro1", motherId = "sis1")
        val kidB = Person(id = "kidB", firstName = "Dina", gender = "Female", fatherId = "bro2", motherId = "sis2")

        val doubleMap = listOf(pGF, pGM, mGF, mGM, bro1, bro2, sis1, sis2, kidA, kidB).associateBy { it.id }
        val doubleRes = tracer.trace("kidA", "kidB", doubleMap)

        assertTrue(doubleRes.isBiologicalBloodRelated)
        assertEquals("Double First Cousins", doubleRes.relationshipType)
        assertEquals(4, doubleRes.degreeOfConsanguinity)
        assertEquals(25.0, doubleRes.sharedBloodPercentage, 0.01)
        assertEquals(4, doubleRes.allBloodlineRoutes.size)
        assertTrue(doubleRes.lineageSide.contains("Both", ignoreCase = true))

        // Mixed: Paternal Full First Cousins (12.5%) + Maternal Second Cousins via great-grandparent couple (+3.125%) = 15.63%
        val ggp1 = Person(id = "ggp1", firstName = "Mateo", gender = "Male", spouseId = "ggp2")
        val ggp2 = Person(id = "ggp2", firstName = "Clara", gender = "Female", spouseId = "ggp1")
        val gpMat1 = Person(id = "gpMat1", firstName = "Lucia", gender = "Female", fatherId = "ggp1", motherId = "ggp2")
        val gpMat2 = Person(id = "gpMat2", firstName = "Teresa", gender = "Female", fatherId = "ggp1", motherId = "ggp2")
        val momA = Person(id = "momA", firstName = "Cynthia", gender = "Female", motherId = "gpMat1")
        val uncleMatB = Person(id = "uncleMatB", firstName = "Mario", gender = "Male", motherId = "gpMat2")

        val mixedBro1 = Person(id = "mb1", firstName = "Danilo", gender = "Male", fatherId = "pGF", motherId = "pGM")
        val mixedBro2 = Person(id = "mb2", firstName = "Eduardo", gender = "Male", fatherId = "pGF", motherId = "pGM")

        val childA = Person(id = "chA", firstName = "Gabriel", gender = "Male", fatherId = "mb1", motherId = "momA")
        val childB = Person(id = "chB", firstName = "Paolo", gender = "Male", fatherId = "mb2", motherId = "uncleMatB")

        val mixedMap = listOf(pGF, pGM, ggp1, ggp2, gpMat1, gpMat2, momA, uncleMatB, mixedBro1, mixedBro2, childA, childB)
            .associateBy { it.id }
        val mixedRes = tracer.trace("chA", "chB", mixedMap)

        assertTrue(mixedRes.isBiologicalBloodRelated)
        assertEquals(4, mixedRes.degreeOfConsanguinity)
        assertEquals(15.63, mixedRes.sharedBloodPercentage, 0.02)
        assertEquals(4, mixedRes.allBloodlineRoutes.size)
        assertTrue(mixedRes.compoundRoles.size >= 2)
    }

    @Test
    fun `trap3_pedigreeCollapseSecondCousinMarriage_noLoopAndAccurateBlood`() {
        val rootF = Person(id = "rf", firstName = "RootF", gender = "Male", spouseId = "rm")
        val rootM = Person(id = "rm", firstName = "RootM", gender = "Female", spouseId = "rf")
        val g2a = Person(id = "g2a", firstName = "Son1", fatherId = "rf", motherId = "rm")
        val g2b = Person(id = "g2b", firstName = "Dau2", fatherId = "rf", motherId = "rm")
        val g3a = Person(id = "g3a", firstName = "ParentA", fatherId = "g2a")
        val g3b = Person(id = "g3b", firstName = "ParentB", motherId = "g2b")
        // Second cousins marry (6th degree)
        val p1 = Person(id = "p1", firstName = "CousinHus", gender = "Male", fatherId = "g3a", spouseId = "p2")
        val p2 = Person(id = "p2", firstName = "CousinWife", gender = "Female", motherId = "g3b", spouseId = "p1")
        val grandkid = Person(id = "gk", firstName = "Descendant", fatherId = "p1", motherId = "p2")
        val unrelated = Person(id = "unr", firstName = "Unrelated", gender = "Male")

        val map = listOf(rootF, rootM, g2a, g2b, g3a, g3b, p1, p2, grandkid, unrelated).associateBy { it.id }
        val resToRoot = tracer.trace("gk", "rf", map)

        assertTrue(resToRoot.isBiologicalBloodRelated)
        assertEquals(4, resToRoot.degreeOfConsanguinity)
        // Two 4th-gen biological routes to RootF (via father p1 AND via mother p2): 2 * 0.5^4 = 12.5%
        assertEquals(12.5, resToRoot.sharedBloodPercentage, 0.01)
    }

    @Test
    fun `trap2_3WayVerifier_distinguishesConfirmedHalfBloodVsMissingMotherTrap`() {
        val gf = Person(id = "gf", firstName = "Fernando", gender = "Male")
        val gm1 = Person(id = "gm1", firstName = "Remedios", gender = "Female")
        val gm2 = Person(id = "gm2", firstName = "Lorna", gender = "Female")

        val dadFull = Person(id = "dad", firstName = "Danilo", gender = "Male", fatherId = "gf", motherId = "gm1")
        val uncleConfirmedHalf = Person(id = "uHalf", firstName = "Roberto", gender = "Male", fatherId = "gf", motherId = "gm2")
        val uncleMissingMom = Person(id = "uMiss", firstName = "Eduardo", gender = "Male", fatherId = "gf", motherId = null)

        val gabriel = Person(id = "gab", firstName = "Gabriel", gender = "Male", fatherId = "dad")
        val confirmedHalfCousin = Person(id = "cHalf", firstName = "Bea", gender = "Female", fatherId = "uHalf")
        val missingMomCousin = Person(id = "cMiss", firstName = "Sofia", gender = "Female", fatherId = "uMiss")

        val map = listOf(gf, gm1, gm2, dadFull, uncleConfirmedHalf, uncleMissingMom, gabriel, confirmedHalfCousin, missingMomCousin)
            .associateBy { it.id }

        val confirmedRes = tracer.trace("gab", "cHalf", map)
        assertEquals(100, confirmedRes.confidenceScore)
        assertEquals(6.25, confirmedRes.sharedBloodPercentage, 0.01)
        assertTrue(confirmedRes.missingParentHints.isEmpty())
        assertEquals("Half-First Cousins", confirmedRes.bloodlineSubtype)

        val missingRes = tracer.trace("gab", "cMiss", map)
        assertEquals(75, missingRes.confidenceScore)
        assertEquals(6.25, missingRes.sharedBloodPercentage, 0.01)
        assertTrue(missingRes.missingParentHints.any { it.contains("Eduardo") && it.contains("mother", ignoreCase = true) })
        assertTrue(missingRes.confidenceSummary.contains("75% Confidence", ignoreCase = true))
    }

    @Test
    fun `unmarriedBiologicalCoParents_downwardScanCatchesSharedChildWithZeroBlood`() {
        val juan = Person(id = "j1", firstName = "Juan", lastName = "Mendoza", gender = "Male")
        val maria = Person(id = "m1", firstName = "Maria", lastName = "Santos", gender = "Female")
        val pedro = Person(id = "p1", firstName = "Pedro", lastName = "Mendoza", gender = "Male", fatherId = "j1", motherId = "m1")

        val map = listOf(juan, maria, pedro).associateBy { it.id }
        val res = tracer.trace("j1", "m1", map)

        assertTrue(res.isRelated)
        assertFalse(res.isBiologicalBloodRelated)
        assertEquals(0, res.degreeOfConsanguinity)
        assertEquals(0.0, res.sharedBloodPercentage, 0.001)
        assertFalse(res.isMarriageProhibited)
        assertEquals(1, res.sharedDescendants.size)
        assertEquals("p1", res.sharedDescendants.first().id)
        assertTrue(res.relationshipType.contains("Co-Parent", ignoreCase = true))
    }

    @Test
    fun `trap4_legacyAdoptiveParentAndAdoptiveSiblings_strictlyZeroBloodConsanguinity`() {
        val adopter = Person(id = "ad", firstName = "Danilo", lastName = "Morales", gender = "Male")
        val adoptedSon = Person(id = "as", firstName = "Lucas", lastName = "Reyes", gender = "Male", fatherId = "ad", fatherRelationshipType = "Adoptive")
        val bioDaughter = Person(id = "bd", firstName = "Andrea", lastName = "Morales", gender = "Female", fatherId = "ad", fatherRelationshipType = "Biological")

        val map = listOf(adopter, adoptedSon, bioDaughter).associateBy { it.id }

        val parentRes = tracer.trace("ad", "as", map)
        assertTrue(parentRes.isRelated)
        assertFalse(parentRes.isBiologicalBloodRelated)
        assertEquals(0, parentRes.degreeOfConsanguinity)
        assertEquals(0.0, parentRes.sharedBloodPercentage, 0.001)
        assertNull(parentRes.commonAncestor)
        assertTrue(parentRes.isMarriageProhibited)

        val siblingRes = tracer.trace("as", "bd", map)
        assertTrue(siblingRes.isRelated)
        assertFalse(siblingRes.isBiologicalBloodRelated)
        assertEquals(0, siblingRes.degreeOfConsanguinity) // Fixed from old buggy 2!
        assertEquals(0.0, siblingRes.sharedBloodPercentage, 0.001)
        assertNull(siblingRes.commonAncestor)
        assertTrue(siblingRes.isMarriageProhibited)
        assertTrue(siblingRes.legalArticle.contains("38(7)"))
    }

    @Test
    fun `trap5_disconnectedFloatingBranches_identifiesIslandSeparation`() {
        val maloneDad = Person(id = "mDad", firstName = "Arthur", lastName = "Malone", gender = "Male")
        val maloneKid = Person(id = "mKid", firstName = "Karl", lastName = "Malone", gender = "Male", fatherId = "mDad")
        val moralesDad = Person(id = "moDad", firstName = "Danilo", lastName = "Morales", gender = "Male")
        val moralesKid = Person(id = "moKid", firstName = "Gabriel", lastName = "Morales", gender = "Male", fatherId = "moDad")

        val map = listOf(maloneDad, maloneKid, moralesDad, moralesKid).associateBy { it.id }
        val res = tracer.trace("mKid", "moKid", map)

        assertFalse(res.isRelated)
        assertFalse(res.isBiologicalBloodRelated)
        assertEquals(0.0, res.sharedBloodPercentage, 0.001)
        assertTrue(res.isDisconnectedBranch)
        assertTrue(res.disconnectedBranchNote.contains("unlinked branch", ignoreCase = true))
    }

    @Test
    fun `trap8_compoundConsanguineousParentage_fatherDaughter75_motherSon75_grandparentGranddaughter62Point5`() {
        // 1. Father (Juan) + Daughter (Ana) -> Baby1
        val juan = Person(id = "juan", firstName = "Juan", lastName = "Cruz", gender = "Male")
        val ana = Person(id = "ana", firstName = "Ana", lastName = "Cruz", gender = "Female", fatherId = "juan")
        val baby1 = Person(
            id = "baby1", firstName = "Clara", lastName = "Cruz", gender = "Female",
            fatherId = "juan", motherId = "ana",
            isVerifiedConsanguineousBirth = true,
            consanguineousParentageNote = "Biological Father & Daughter (No Marriage Link)"
        )
        // Grandfather -> Mother Elena -> Granddaughter Sofia -> Grandfather + Granddaughter -> Baby2
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Cruz", gender = "Female", fatherId = "juan")
        val sofia = Person(id = "sofia", firstName = "Sofia", lastName = "Cruz", gender = "Female", motherId = "elena")
        val baby2 = Person(
            id = "baby2", firstName = "Mateo", lastName = "Cruz", gender = "Male",
            fatherId = "juan", motherId = "sofia",
            isVerifiedConsanguineousBirth = true,
            consanguineousParentageNote = "Grandfather & Granddaughter (No Marriage Link)"
        )

        // 2. Mother (Lorna) + Son (Paolo) -> Baby3
        val lorna = Person(id = "lorna", firstName = "Lorna", lastName = "Reyes", gender = "Female")
        val paolo = Person(id = "paolo", firstName = "Paolo", lastName = "Reyes", gender = "Male", motherId = "lorna")
        val baby3 = Person(
            id = "baby3", firstName = "Nico", lastName = "Reyes", gender = "Male",
            fatherId = "paolo", motherId = "lorna",
            isVerifiedConsanguineousBirth = true,
            consanguineousParentageNote = "Mother & Biological Son (No Marriage Link)"
        )

        val map = listOf(juan, ana, baby1, elena, sofia, baby2, lorna, paolo, baby3).associateBy { it.id }

        // Father + Daughter -> Baby1: Juan is 1° Father (50%) + 2° Maternal GF (25%) = 75.0%
        val traceFatherBaby1 = tracer.trace("baby1", "juan", map)
        assertTrue(traceFatherBaby1.isBiologicalBloodRelated)
        assertEquals(75.0, traceFatherBaby1.sharedBloodPercentage, 0.01)
        assertEquals(1, traceFatherBaby1.degreeOfConsanguinity)
        assertEquals(2, traceFatherBaby1.compoundRoles.size)

        // Baby1 <-> Ana: 1° Mother (50%) + 2° Paternal Half-Sister (25%) = 75.0%
        val traceMotherBaby1 = tracer.trace("baby1", "ana", map)
        assertEquals(75.0, traceMotherBaby1.sharedBloodPercentage, 0.01)
        assertEquals(2, traceMotherBaby1.compoundRoles.size)

        // Grandfather + Granddaughter -> Baby2: 1° Father (50%) + 3° Great-Grandfather (12.5%) = 62.5%
        val traceGfBaby2 = tracer.trace("baby2", "juan", map)
        assertTrue(traceGfBaby2.isBiologicalBloodRelated)
        assertEquals(62.5, traceGfBaby2.sharedBloodPercentage, 0.01)
        assertEquals(2, traceGfBaby2.compoundRoles.size)

        // Mother + Son -> Baby3: 1° Mother (50%) + 2° Paternal Grandmother (25%) = 75.0%
        val traceMotherBaby3 = tracer.trace("baby3", "lorna", map)
        assertEquals(75.0, traceMotherBaby3.sharedBloodPercentage, 0.01)

        // Generation Hierarchy Layout Safety Check: Juan=1, Elena=2, Sofia=3, Baby2=4 (no spouse alignment flattening!)
        val gens = GenerationHierarchyEngine.computeGenerations1Based(map.values.toList())
        assertEquals(1, gens["juan"])
        assertEquals(2, gens["elena"])
        assertEquals(3, gens["sofia"])
        assertEquals(4, gens["baby2"])
    }

    @Test
    fun `scalabilityAndConcurrency_20ThreadsOnBugarin200_and_10000NodeBatchedScan`() {
        // 1. 20 Concurrent Threads tracing on the real 200-member Bugarin Clan
        val bugarinList = BugarinClanData.createMembers()
        val bugarinSnapshot = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersons(bugarinList)
        val pool = Executors.newFixedThreadPool(20)
        val tasks = (0 until 20).map { idx ->
            Callable {
                val pA = bugarinList[idx % bugarinList.size].id
                val pB = bugarinList[(idx * 7 + 19) % bugarinList.size].id
                val res = tracer.trace(pA, pB, bugarinSnapshot.personById, bugarinSnapshot)
                assertNotNull(res)
                true
            }
        }
        val futures = pool.invokeAll(tasks)
        pool.shutdown()
        assertTrue(futures.all { it.get() })

        // 2. 10,000-Node Realistic Multi-Family Clan Batched Scan Benchmark + Mid-Scan Cancellation
        val synthetic10k = LinkedHashMap<String, Person>(10_000)
        // First 200 root ancestors (100 unrelated founding couples across clans)
        for (r in 0 until 200 step 2) {
            synthetic10k["n_$r"] = Person(id = "n_$r", firstName = "FounderM$r", gender = "Male", spouseId = "n_${r + 1}")
            synthetic10k["n_${r + 1}"] = Person(id = "n_${r + 1}", firstName = "FounderF$r", gender = "Female", spouseId = "n_$r")
        }
        // Remaining 9,800 descendants branching realistically (each pair of siblings picks external spouses)
        for (i in 200 until 10_000) {
            val isChildOfLine = (i % 3 != 2) // 2 children per couple, 1 married-in external spouse
            if (isChildOfLine) {
                val parentCoupleBase = ((i - 200) / 6) * 2
                val fIdx = parentCoupleBase.coerceAtMost(i - 2)
                val mIdx = (fIdx + 1).coerceAtMost(i - 1)
                synthetic10k["n_$i"] = Person(
                    id = "n_$i",
                    firstName = "Member$i",
                    gender = if (i % 2 == 0) "Male" else "Female",
                    fatherId = "n_$fIdx",
                    motherId = "n_$mIdx"
                )
            } else {
                synthetic10k["n_$i"] = Person(
                    id = "n_$i",
                    firstName = "Spouse$i",
                    gender = if (i % 2 == 0) "Male" else "Female",
                    spouseId = "n_${i - 1}"
                )
            }
        }

        val snap10k = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(synthetic10k)
        assertEquals(10_000, snap10k.nodeById.size)

        val batchCallbacks = AtomicInteger(0)
        val startMs = System.currentTimeMillis()
        val fullScan = BloodlineStateEngine.scanWholeBloodlineBatched(
            focalPersonId = "n_9999",
            snapshot = snap10k
        ) { _, _, _ ->
            batchCallbacks.incrementAndGet()
        }
        val elapsedMs = System.currentTimeMillis() - startMs

        assertFalse(fullScan.wasCanceled)
        assertEquals(9_999, fullScan.totalScanned)
        assertEquals(40, batchCallbacks.get()) // 9,999 / 250 = 40 batches
        assertTrue("10,000-node scan took ${elapsedMs}ms (must finish cleanly under 3000ms)", elapsedMs < 3000)

        // Verify cancellation works immediately after 2 batches
        val cancelFlag = AtomicBoolean(false)
        val canceledScan = BloodlineStateEngine.scanWholeBloodlineBatched(
            focalPersonId = "n_9999",
            snapshot = snap10k,
            cancelToken = cancelFlag
        ) { batchesDone, _, _ ->
            if (batchesDone >= 2) cancelFlag.set(true)
        }
        assertTrue(canceledScan.wasCanceled)
        assertEquals(2, canceledScan.batchesCompleted)
    }

    @Test
    fun `phase2_art38AdoptiveMarriageBars_allFiveClausesBlockedWithZeroDegree`() {
        val mve = com.example.btproject2.engine.MarriageValidationEngine()

        // 1) Adopter <-> Adopted child ("Adoptive")
        val adopter = Person(id = "adp1", firstName = "Roberto", gender = "Male", birthDate = "1960-01-01", spouseId = "adp_w")
        val adopterSpouse = Person(id = "adp_w", firstName = "Elena", gender = "Female", birthDate = "1962-01-01", spouseId = "adp1")
        val adoptedDaughter = Person(
            id = "ad_d", firstName = "Carla", gender = "Female", birthDate = "1995-01-01",
            fatherId = "adp1", fatherRelationshipType = "Adoptive"
        )
        // Legacy "Adopted" label
        val adoptedSonLegacy = Person(
            id = "ad_s", firstName = "Marco", gender = "Male", birthDate = "1996-01-01",
            fatherId = "adp1", fatherRelationshipType = "Adopted", spouseId = "ad_s_w"
        )
        val wifeOfAdoptedSon = Person(id = "ad_s_w", firstName = "Sofia", gender = "Female", birthDate = "1996-06-01", spouseId = "ad_s")
        val bioSonOfAdopter = Person(
            id = "bio_s", firstName = "Miguel", gender = "Male", birthDate = "1993-01-01",
            fatherId = "adp1", fatherRelationshipType = "Biological"
        )
        val femaleAdopter = Person(id = "adp_f", firstName = "Lucia", gender = "Female", birthDate = "1964-01-01")
        val adoptedBoy2 = Person(
            id = "ad_b2", firstName = "Paolo", gender = "Male", birthDate = "1997-01-01",
            motherId = "adp_f", motherRelationshipType = "Adopted"
        )
        val adoptedGirl2 = Person(
            id = "ad_g2", firstName = "Bea", gender = "Female", birthDate = "1998-01-01",
            motherId = "adp_f", motherRelationshipType = "Adoptive"
        )

        val map = listOf(adopter, adopterSpouse, adoptedDaughter, adoptedSonLegacy, wifeOfAdoptedSon, bioSonOfAdopter, femaleAdopter, adoptedBoy2, adoptedGirl2)
            .associateBy { it.id }

        // Art. 38(4): Adopter <-> Adopted
        val c1 = mve.validateSpouseConnection("adp1", "ad_d", map)
        assertFalse(c1.isAllowed)
        assertEquals(0, c1.degree)
        assertTrue(c1.failedValidations.contains(com.example.btproject2.engine.MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))

        // Art. 38(5): Surviving spouse of adopter <-> Adopted ("Adopted" legacy check too)
        val c2 = mve.validateSpouseConnection("adp_w", "ad_s", map)
        assertFalse(c2.isAllowed)
        assertEquals(0, c2.degree)
        assertTrue(c2.failedValidations.contains(com.example.btproject2.engine.MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))

        // Art. 38(6): Surviving spouse of adopted child <-> Adopter
        val c3 = mve.validateSpouseConnection("adp1", "ad_s_w", map)
        assertFalse(c3.isAllowed)
        assertEquals(0, c3.degree)
        assertTrue(c3.failedValidations.contains(com.example.btproject2.engine.MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))

        // Art. 38(7): Adopted child <-> Biological child of same adopter
        val c4 = mve.validateSpouseConnection("ad_d", "bio_s", map)
        assertFalse(c4.isAllowed)
        assertEquals(0, c4.degree)
        assertTrue(c4.failedValidations.contains(com.example.btproject2.engine.MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))

        // Art. 38(8): Adopted children of the same adopter
        val c5 = mve.validateSpouseConnection("ad_b2", "ad_g2", map)
        assertFalse(c5.isAllowed)
        assertEquals(0, c5.degree)
        assertTrue(c5.failedValidations.contains(com.example.btproject2.engine.MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))
    }

    @Test
    fun `phase2_policy1VerifiedConsanguineousBirth_auditWarningAndConflictScannerAndOverrideGate`() {
        val father = Person(id = "f1", firstName = "Tomas", lastName = "Reyes", gender = "Male", birthDate = "1960-01-01")
        val daughter = Person(
            id = "d1", firstName = "Liza", lastName = "Reyes", gender = "Female", birthDate = "1985-01-01",
            fatherId = "f1", fatherRelationshipType = "Biological"
        )
        val confirmedChild = Person(
            id = "c1", firstName = "Marco", lastName = "Reyes", gender = "Male", birthDate = "2008-01-01",
            fatherId = "f1", fatherRelationshipType = "Biological",
            motherId = "d1", motherRelationshipType = "Biological",
            isVerifiedConsanguineousBirth = true,
            consanguineousParentageNote = "Biological child confirmed without marriage (Parent and Child)"
        )
        val all = listOf(father, daughter, confirmedChild)
        val map = all.associateBy { it.id }

        val flv = com.example.btproject2.engine.FamilyLinkValidator
        val coCheck = flv.validateCoParents(father, daughter, all)
        assertFalse(coCheck.isValid)
        assertTrue(flv.isConsanguineousCoParentOverrideEligible(coCheck))

        // Chronological / same-person must NEVER be override-eligible
        val samePersonCheck = flv.validateCoParents(father, father, all)
        assertFalse(flv.isConsanguineousCoParentOverrideEligible(samePersonCheck))
        val youngDead = Person(id = "f_dead", firstName = "Dead", gender = "Male", birthDate = "1900-01-01", isLiving = false, deathDate = "1910-01-01")
        val laterMom = Person(id = "m_later", firstName = "Late", gender = "Female", birthDate = "1990-01-01")
        val chronoCheck = flv.validateCoParents(youngDead, laterMom, listOf(youngDead, laterMom))
        assertFalse(flv.isConsanguineousCoParentOverrideEligible(chronoCheck))

        // FamilyRelationshipService: bio parentage allowed when confirmed, spouse ALWAYS blocked
        val service = com.example.btproject2.service.FamilyRelationshipService()
        val bioCheck = service.checkProposedRelationship(
            type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT,
            primaryPersonId = "c1",
            secondaryPersonId = "f1",
            tree = map
        )
        assertTrue(bioCheck.isAllowed)

        val spouseCheck = service.checkProposedRelationship(
            type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.SPOUSE,
            primaryPersonId = "f1",
            secondaryPersonId = "d1",
            tree = map
        )
        assertFalse(spouseCheck.isAllowed)

        // Audit emits WARNING "Legally Unacceptable · Pedigree Collapse" (not CRITICAL_ERROR)
        val audit = service.auditFamilyTree(map)
        assertTrue(audit.issues.any {
            it.severity == com.example.btproject2.service.FamilyRelationshipService.AuditSeverity.WARNING &&
                it.title.contains("Legally Unacceptable", ignoreCase = true) &&
                it.title.contains("Pedigree Collapse", ignoreCase = true)
        })
        assertFalse(audit.issues.any {
            it.severity == com.example.btproject2.service.FamilyRelationshipService.AuditSeverity.CRITICAL_ERROR &&
                it.title.contains("Prohibited Co-Parents")
        })

        // ConflictScanner must not emit prohibited_coparents error for confirmed child
        val conflicts = com.example.btproject2.engine.ConflictScanner().scanAll(all)
        assertFalse(conflicts.any { it.type == "prohibited_coparents" && it.personId == "c1" })

        // Unconfirmed consanguineous child STILL produces CRITICAL_ERROR + prohibited_coparents conflict
        val unconfirmedChild = confirmedChild.copy(isVerifiedConsanguineousBirth = false, consanguineousParentageNote = "")
        val unconfirmedAudit = service.auditFamilyTree(listOf(father, daughter, unconfirmedChild).associateBy { it.id })
        assertTrue(unconfirmedAudit.issues.any {
            it.severity == com.example.btproject2.service.FamilyRelationshipService.AuditSeverity.CRITICAL_ERROR &&
                it.title.contains("Prohibited Co-Parents")
        })
        val unconfirmedConflicts = com.example.btproject2.engine.ConflictScanner().scanAll(listOf(father, daughter, unconfirmedChild))
        assertTrue(unconfirmedConflicts.any { it.type == "prohibited_coparents" && it.personId == "c1" })
    }

    @Test
    fun `bloodlineLenses_paternalMaternalBothSidesAndFourthDegree_strictlyAccurateAcrossAllRelativeTypes`() {
        // Grandparents (Paternal & Maternal)
        val pGf = Person(id = "pGf", firstName = "Mateo", lastName = "Bugarin", gender = "Male", spouseId = "pGm")
        val pGm = Person(id = "pGm", firstName = "Rosario", lastName = "Reyes", gender = "Female", spouseId = "pGf")
        val mGf = Person(id = "mGf", firstName = "Pedro", lastName = "Santos", gender = "Male", spouseId = "mGm")
        val mGm = Person(id = "mGm", firstName = "Lucia", lastName = "Cruz", gender = "Female", spouseId = "mGf")

        // Great-grandparents on paternal line for 6th-degree second cousin test
        val pGgf = Person(id = "pGgf", firstName = "Luis", lastName = "Bugarin", gender = "Male", spouseId = "pGgm")
        val pGgm = Person(id = "pGgm", firstName = "Teresa", lastName = "Alba", gender = "Female", spouseId = "pGgf")
        val pGfWithParents = pGf.copy(fatherId = "pGgf", motherId = "pGgm")
        val pGreatAunt = Person(id = "pGreatAunt", firstName = "ClaraSr", lastName = "Bugarin", gender = "Female", fatherId = "pGgf", motherId = "pGgm")
        val pFirstCousinOnceRemoved = Person(id = "p1c1r", firstName = "Ernesto", lastName = "Bugarin", gender = "Male", motherId = "pGreatAunt")
        val secondCousin6thDeg = Person(id = "c2nd6", firstName = "Dante", lastName = "Bugarin", gender = "Male", fatherId = "p1c1r")

        // Parents + Paternal Uncle + Maternal Aunt
        val dad = Person(id = "dad", firstName = "Antonio", lastName = "Bugarin", gender = "Male", fatherId = "pGf", motherId = "pGm", spouseId = "mom")
        val mom = Person(id = "mom", firstName = "Elena", lastName = "Santos", gender = "Female", fatherId = "mGf", motherId = "mGm", spouseId = "dad")
        val pUncle = Person(id = "pUncle", firstName = "Ramon", lastName = "Bugarin", gender = "Male", fatherId = "pGf", motherId = "pGm")
        val pCousin = Person(id = "pCousin", firstName = "Paolo", lastName = "Bugarin", gender = "Male", fatherId = "pUncle")
        val mAunt = Person(id = "mAunt", firstName = "Lorna", lastName = "Santos", gender = "Female", fatherId = "mGf", motherId = "mGm")
        val mCousin = Person(id = "mCousin", firstName = "Bea", lastName = "Santos", gender = "Female", motherId = "mAunt")

        // Focal + Full Sister + Full Nephew + Paternal Half-Brother + Maternal Half-Sister
        val focal = Person(id = "focal", firstName = "Renzy", lastName = "Bugarin", gender = "Male", fatherId = "dad", motherId = "mom", spouseId = "spouse")
        val fullSister = Person(id = "fullSis", firstName = "Clara", lastName = "Bugarin", gender = "Female", fatherId = "dad", motherId = "mom")
        val fullNephew = Person(id = "fullNephew", firstName = "Gino", lastName = "Bugarin", gender = "Male", motherId = "fullSis")
        val patHalfBro = Person(id = "patHalfBro", firstName = "Marco", lastName = "Bugarin", gender = "Male", fatherId = "dad", motherId = "otherMom")
        val otherMom = Person(id = "otherMom", firstName = "Sonia", lastName = "Vega", gender = "Female")
        val matHalfSis = Person(id = "matHalfSis", firstName = "Gina", lastName = "Santos", gender = "Female", fatherId = "otherDad", motherId = "mom")
        val otherDad = Person(id = "otherDad", firstName = "Mario", lastName = "Diaz", gender = "Male")

        // Non-bloodline + Descendants (Bio Son, Adopted Son, Step Child)
        val spouse = Person(id = "spouse", firstName = "Camille", lastName = "Doroteo", gender = "Female", spouseId = "focal")
        val bioSon = Person(id = "bioSon", firstName = "Lucas", lastName = "Bugarin", gender = "Male", fatherId = "focal", motherId = "spouse")
        val adoptedSon = Person(id = "adoptedSon", firstName = "Nico", lastName = "Bugarin", gender = "Male", fatherId = "focal", fatherRelationshipType = "Adoptive")
        val stepDaughter = Person(id = "stepDau", firstName = "Mira", lastName = "Doroteo", gender = "Female", motherId = "spouse", motherRelationshipType = "Biological", fatherId = "focal", fatherRelationshipType = "Step")

        val all = listOf(
            pGgf, pGgm, pGfWithParents, pGm, mGf, mGm,
            pGreatAunt, pFirstCousinOnceRemoved, secondCousin6thDeg,
            dad, mom, pUncle, pCousin, mAunt, mCousin,
            focal, fullSister, fullNephew, patHalfBro, otherMom, matHalfSis, otherDad,
            spouse, bioSon, adoptedSon, stepDaughter
        )
        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersons(all)
        val scanMap = BloodlineStateEngine.scanWholeBloodlineBatched("focal", snap).bloodlineMapById

        // 1. Direct Ascendants preserve Paternal vs Maternal side strictly
        assertEquals(BloodlineStateEngine.LineageSide.PATERNAL.displayLabel, scanMap["dad"]?.lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.PATERNAL.displayLabel, scanMap["pGf"]?.lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.PATERNAL.displayLabel, scanMap["pGm"]?.lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.MATERNAL.displayLabel, scanMap["mom"]?.lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.MATERNAL.displayLabel, scanMap["mGf"]?.lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.MATERNAL.displayLabel, scanMap["mGm"]?.lineageSide)

        // 2. Full Sister & Full Nephew aggregate BOTH father and mother routes
        assertEquals(BloodlineStateEngine.LineageSide.BOTH_SIDES.displayLabel, scanMap["fullSis"]?.lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.BOTH_SIDES.displayLabel, scanMap["fullNephew"]?.lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.PATERNAL.displayLabel, scanMap["patHalfBro"]?.lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.MATERNAL.displayLabel, scanMap["matHalfSis"]?.lineageSide)

        // 3. Direct Descendants are Direct Lineal (bright in Pure Blood / <=4th Deg, dimmed in Paternal / Maternal)
        assertEquals(BloodlineStateEngine.LineageSide.DIRECT_LINEAL.displayLabel, scanMap["bioSon"]?.lineageSide)

        // 4. All 5 Lens Filter Checks via matchesBloodlineLens()
        // PATERNAL
        for (id in listOf("dad", "pGf", "pGm", "pUncle", "pCousin", "patHalfBro", "fullSis", "fullNephew", "secondCousin6thDeg".let { "c2nd6" })) {
            assertTrue("Expected $id bright in PATERNAL", BloodlineStateEngine.matchesBloodlineLens("PATERNAL", false, scanMap[id]))
        }
        for (id in listOf("mom", "mGf", "mGm", "mAunt", "mCousin", "matHalfSis", "bioSon", "spouse", "adoptedSon", "stepDau")) {
            assertFalse("Expected $id dimmed in PATERNAL", BloodlineStateEngine.matchesBloodlineLens("PATERNAL", false, scanMap[id]))
        }

        // MATERNAL
        for (id in listOf("mom", "mGf", "mGm", "mAunt", "mCousin", "matHalfSis", "fullSis", "fullNephew")) {
            assertTrue("Expected $id bright in MATERNAL", BloodlineStateEngine.matchesBloodlineLens("MATERNAL", false, scanMap[id]))
        }
        for (id in listOf("dad", "pGf", "pGm", "pUncle", "pCousin", "patHalfBro", "bioSon", "spouse", "adoptedSon", "stepDau", "c2nd6")) {
            assertFalse("Expected $id dimmed in MATERNAL", BloodlineStateEngine.matchesBloodlineLens("MATERNAL", false, scanMap[id]))
        }

        // PURE_BLOOD
        assertTrue(BloodlineStateEngine.matchesBloodlineLens("PURE_BLOOD", false, scanMap["bioSon"]))
        assertTrue(BloodlineStateEngine.matchesBloodlineLens("PURE_BLOOD", false, scanMap["c2nd6"]))
        assertFalse(BloodlineStateEngine.matchesBloodlineLens("PURE_BLOOD", false, scanMap["spouse"]))
        assertFalse(BloodlineStateEngine.matchesBloodlineLens("PURE_BLOOD", false, scanMap["adoptedSon"]))
        assertFalse(BloodlineStateEngine.matchesBloodlineLens("PURE_BLOOD", false, scanMap["stepDau"]))

        // FOURTH_DEGREE
        assertTrue(BloodlineStateEngine.matchesBloodlineLens("FOURTH_DEGREE", false, scanMap["pCousin"])) // 4th degree
        assertTrue(BloodlineStateEngine.matchesBloodlineLens("FOURTH_DEGREE", false, scanMap["mCousin"])) // 4th degree
        assertTrue(BloodlineStateEngine.matchesBloodlineLens("FOURTH_DEGREE", false, scanMap["bioSon"]))  // 1st degree
        assertFalse(BloodlineStateEngine.matchesBloodlineLens("FOURTH_DEGREE", false, scanMap["c2nd6"]))  // 6th degree
        assertFalse(BloodlineStateEngine.matchesBloodlineLens("FOURTH_DEGREE", false, scanMap["spouse"]))

        // ALL + Focal always match
        assertTrue(BloodlineStateEngine.matchesBloodlineLens("PATERNAL", true, null))
        assertTrue(BloodlineStateEngine.matchesBloodlineLens("MATERNAL", true, null))
        assertTrue(BloodlineStateEngine.matchesBloodlineLens("ALL", false, scanMap["spouse"]))

        // 5. tracePair global consistency check
        assertEquals(BloodlineStateEngine.LineageSide.PATERNAL.displayLabel, BloodlineStateEngine.tracePair("focal", "dad", snap).lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.PATERNAL.displayLabel, BloodlineStateEngine.tracePair("focal", "pGm", snap).lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.MATERNAL.displayLabel, BloodlineStateEngine.tracePair("focal", "mom", snap).lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.MATERNAL.displayLabel, BloodlineStateEngine.tracePair("focal", "mGf", snap).lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.BOTH_SIDES.displayLabel, BloodlineStateEngine.tracePair("focal", "fullSis", snap).lineageSide)
        assertEquals(BloodlineStateEngine.LineageSide.DIRECT_LINEAL.displayLabel, BloodlineStateEngine.tracePair("focal", "bioSon", snap).lineageSide)
    }

    @Test
    fun `bloodlineLenses_gen1FounderWithNoParents_hasZeroPaternalAndMaternalRelativesButKeepsDescendantsInPureBlood`() {
        val founder = Person(id = "f1", firstName = "Mateo", lastName = "Bugarin", gender = "Male", spouseId = "f2")
        val spouse = Person(id = "f2", firstName = "Rosario", lastName = "Reyes", gender = "Female", spouseId = "f1")
        val son = Person(id = "s1", firstName = "Antonio", lastName = "Bugarin", gender = "Male", fatherId = "f1", motherId = "f2")
        val grandkid = Person(id = "g1", firstName = "Renzy", lastName = "Bugarin", gender = "Male", fatherId = "s1")

        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersons(listOf(founder, spouse, son, grandkid))
        val scanMap = BloodlineStateEngine.scanWholeBloodlineBatched("f1", snap).bloodlineMapById

        val others = listOf("f2", "s1", "g1")
        assertEquals(0, others.count { BloodlineStateEngine.matchesBloodlineLens("PATERNAL", false, scanMap[it]) })
        assertEquals(0, others.count { BloodlineStateEngine.matchesBloodlineLens("MATERNAL", false, scanMap[it]) })
        assertEquals(2, others.count { BloodlineStateEngine.matchesBloodlineLens("PURE_BLOOD", false, scanMap[it]) })
        assertEquals(2, others.count { BloodlineStateEngine.matchesBloodlineLens("FOURTH_DEGREE", false, scanMap[it]) })
    }

    @Test
    fun `policy1_uncleOrGreatUncleAndNiece_pickerLiveGuardSaveAndBloodlineWorkWhileMarriageStaysBlocked`() {
        // Great-grandfather (GGF) has two sons: Lolo (great-uncle/uncle) and Brother (father of Parent -> Niece)
        val ggf = Person(id = "ggf", firstName = "Mateo", lastName = "Santos", gender = "Male", birthDate = "1925-01-01")
        val loloUncle = Person(id = "lolo", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1955-03-10", fatherId = "ggf")
        val brother = Person(id = "bro", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1958-06-15", fatherId = "ggf")
        val niece = Person(id = "niece", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "1986-04-20", fatherId = "bro")
        val baseTree = listOf(ggf, loloUncle, brother, niece)

        val newChildDraft = Person(
            id = "baby_new",
            firstName = "Carlo",
            lastName = "Santos",
            gender = "Male",
            birthDate = "2010-08-12",
            fatherId = "lolo",
            fatherRelationshipType = "Biological"
        )

        // 1. Mother picker with Father = Uncle/Lolo MUST keep Niece selectable in Eligible (with Close Family hint)
        val motherPartition = com.example.btproject2.engine.MemberLinkingEligibilityEngine.evaluateCandidates(
            role = com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole.MOTHER,
            draftPerson = newChildDraft,
            allMembers = baseTree,
            otherParent = loloUncle,
            allowConsanguineousCoParentsForReview = true
        )
        val nieceCandidate = motherPartition.eligible.find { it.person.id == "niece" }
        assertNotNull("Niece must remain selectable for Policy 1 confirmation instead of locked in Restricted", nieceCandidate)
        assertTrue(
            nieceCandidate!!.subtitle.contains("Legally Unacceptable", ignoreCase = true) &&
                nieceCandidate.subtitle.contains("PEDIGREE COLLAPSE", ignoreCase = true)
        )

        // 2. Live form guard MUST NOT emit a BLOCKING error; it shows a non-blocking Policy Check SOFT_HINT before Save
        val liveDraft = com.example.btproject2.engine.MemberFormLiveValidator.MemberFormDraft(
            existingPersonId = "",
            firstName = "Carlo",
            lastName = "Santos",
            gender = "Male",
            birthDate = "2010-08-12",
            father = loloUncle,
            mother = niece
        )
        val liveReport = com.example.btproject2.engine.MemberFormLiveValidator.validateMemberFormLive(liveDraft, baseTree)
        assertFalse("Live form must not hard-block before confirmation dialog", liveReport.hasBlockingErrors)
        val motherHint = liveReport.issueFor(com.example.btproject2.engine.MemberFormLiveValidator.FIELD_MOTHER)
        assertNotNull(motherHint)
        assertEquals(com.example.btproject2.engine.MemberFormLiveValidator.GuardSeverity.SOFT_HINT, motherHint!!.severity)

        // 3. Co-parent check flags Prohibited Co-Parents (Uncle & Niece - Art. 38) and marks it override-eligible
        val coCheck = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(loloUncle, niece, baseTree)
        assertFalse(coCheck.isValid)
        assertTrue(com.example.btproject2.engine.FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck))

        // 4. Marriage between Uncle/Lolo and Niece stays 100% BLOCKED
        val service = com.example.btproject2.service.FamilyRelationshipService()
        val marriageCheck = service.checkProposedRelationship(
            type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.SPOUSE,
            primaryPersonId = "lolo",
            secondaryPersonId = "niece",
            tree = baseTree.associateBy { it.id }
        )
        assertFalse("Marriage between Uncle/Lolo and Niece must remain strictly blocked", marriageCheck.isAllowed)

        // 5. After user confirms "Yes, Record Real Child (Not Married)", final comprehensive save validation PASSES
        val confirmedChild = newChildDraft.copy(
            motherId = "niece",
            motherRelationshipType = "Biological",
            isVerifiedConsanguineousBirth = true,
            consanguineousParentageNote = "Biological child confirmed without marriage (Uncle & Niece)"
        )
        val fullTree = baseTree + confirmedChild
        val saveValidation = com.example.btproject2.engine.FamilyLinkValidator.validatePersonComprehensive(
            confirmedChild,
            fullTree
        )
        assertTrue(
            "Confirmed close-family biological child must pass final save validation; errors=${saveValidation.errors.map { it.title }}",
            saveValidation.isValid
        )

        // 6. Biological bloodline tracing computes real multi-path shared blood cleanly
        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersons(fullTree)
        val traceToFather = BloodlineStateEngine.tracePair("baby_new", "lolo", snap)
        val traceToMother = BloodlineStateEngine.tracePair("baby_new", "niece", snap)
        assertTrue(traceToFather.isBiologicalBloodRelated)
        assertTrue(traceToMother.isBiologicalBloodRelated)
        assertTrue("Child shares >50% biological blood with father via direct + uncle-niece paths", traceToFather.sharedBloodPercentage > 50.0)
        assertTrue("Child shares >50% biological blood with mother via direct + uncle-niece paths", traceToMother.sharedBloodPercentage > 50.0)
    }
}
