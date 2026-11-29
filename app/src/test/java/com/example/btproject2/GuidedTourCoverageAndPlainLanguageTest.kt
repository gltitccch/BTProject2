package com.example.btproject2

import com.example.btproject2.education.EducationalContentRepository
import com.example.btproject2.education.EducationalContentRepository.QuickAssistContext
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.utils.KinTraceSpotlightManager
import com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies complete coverage across all 28 TutorialFeatureKey tours and 27 QuickAssistContext
 * entries, non-redundant floating nav tour scoping, individual TRACE mode steps, and plain-English wording.
 */
class GuidedTourCoverageAndPlainLanguageTest {

    private val bottomNavIds = setOf(
        R.id.navHome,
        R.id.navTree,
        R.id.navTrace,
        R.id.navLearn,
        R.id.navManage
    )

    private val purgedJargonTerms = listOf(
        "cascade",
        "lexicon",
        "diagnostics",
        "consanguinity",
        "cycle-prevention",
        "guide crest",
        "clan builder quest",
        "lca",
        "mrca",
        "affinal"
    )

    @Test
    fun all28TutorialFeatureKeysHaveNonEmptyPlainEnglishSteps() {
        val keys = TutorialFeatureKey.values()
        assertEquals(28, keys.size)

        for (key in keys) {
            val steps = KinTraceSpotlightManager.getPresetSteps(key, isViewer = false)
            assertTrue("Preset steps for $key must not be empty", steps.isNotEmpty())

            for (step in steps) {
                assertTrue("Title blank in $key", step.title.isNotBlank())
                assertTrue("Description blank in $key", step.description.isNotBlank())
                assertTrue("Section label blank in $key (${step.title})", step.sectionLabel.isNotBlank())

                val haystack = "${step.sectionLabel} ${step.title} ${step.description} ${step.proTip.orEmpty()}".lowercase()
                for (jargon in purgedJargonTerms) {
                    val wordRegex = Regex("\\b" + Regex.escape(jargon) + "\\b")
                    assertFalse(
                        "Found purged term '$jargon' in $key step '${step.title}'",
                        wordRegex.containsMatchIn(haystack)
                    )
                }
            }
        }
    }

    @Test
    fun bottomNavigationButtonsAreExplainedOnlyOnHomePresets() {
        val homeOnlyKeys = setOf(
            TutorialFeatureKey.HOME_STAGE1_EMPTY,
            TutorialFeatureKey.HOME_STAGE2_DASHBOARD
        )

        for (key in TutorialFeatureKey.values()) {
            val steps = KinTraceSpotlightManager.getPresetSteps(key, isViewer = false)
            val hits = steps.filter { it.targetViewId in bottomNavIds }
            if (key in homeOnlyKeys) {
                assertEquals("Home tour $key must include all 5 floating nav steps", 5, hits.size)
            } else {
                assertTrue(
                    "Non-Home tour $key must NOT redundantly repeat floating nav buttons",
                    hits.isEmpty()
                )
            }
        }
    }

    @Test
    fun traceTourExplainsCheckAPairAndOneToEveryoneIndividually() {
        val traceSteps = KinTraceSpotlightManager.getPresetSteps(TutorialFeatureKey.TRACE_BLOODLINE)
        val compareStep = traceSteps.firstOrNull { it.targetViewId == R.id.btnModeCompare }
        val radarStep = traceSteps.firstOrNull { it.targetViewId == R.id.btnModeRadar }

        assertNotNull("TRACE tour must have an individual step for Check a Pair (btnModeCompare)", compareStep)
        assertNotNull("TRACE tour must have an individual step for One to Everyone (btnModeRadar)", radarStep)
        assertNotNull("Check a Pair step must ensure compare tab is active", compareStep?.onStepEnter)
        assertNotNull("One to Everyone step must ensure radar tab is active", radarStep?.onStepEnter)
    }

    @Test
    fun all27QuickAssistContextsMapToSpotlightKeyAndUsePlainEnglish() {
        assertEquals(
            TutorialFeatureKey.HOME_STAGE1_EMPTY,
            KinTraceQuickAssistBottomSheet.mapContextToTutorialKey(QuickAssistContext.HOME_DASHBOARD, "")
        )
        assertEquals(
            TutorialFeatureKey.HOME_STAGE2_DASHBOARD,
            KinTraceQuickAssistBottomSheet.mapContextToTutorialKey(QuickAssistContext.HOME_DASHBOARD, "tree_1")
        )

        val contexts = QuickAssistContext.values()
        assertEquals(27, contexts.size)

        for (ctx in contexts) {
            val mappedKey = KinTraceQuickAssistBottomSheet.mapContextToTutorialKey(ctx, "tree_1")
            assertNotNull("Context $ctx must map to a TutorialFeatureKey", mappedKey)

            val payload = EducationalContentRepository.getQuickAssistPayload(ctx)
            val haystack = "${payload.title} ${payload.subtitle} ${payload.proTips.joinToString(" ")}".lowercase()
            for (jargon in purgedJargonTerms) {
                val wordRegex = Regex("\\b" + Regex.escape(jargon) + "\\b")
                assertFalse(
                    "Found purged term '$jargon' in QuickAssist payload for $ctx",
                    wordRegex.containsMatchIn(haystack)
                )
            }
        }
    }
}
