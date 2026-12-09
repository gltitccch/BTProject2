package com.example.btproject2

import com.example.btproject2.education.EducationalContentRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KinAcademyCurriculumTest {

    @Test
    fun curriculumHasTwelveInformativeModulesWithSequentialIds() {
        val modules = EducationalContentRepository.getAllModules()
        assertEquals(12, modules.size)
        assertEquals((1..12).toList(), modules.map { it.id })

        for (module in modules) {
            assertTrue("Module ${module.id} must have at least 2 detailed sections", module.detailedSections.size >= 2)
            assertTrue("Module ${module.id} summary must be informative", module.summary.length >= 60)
        }
    }

    @Test
    fun allFourTopicFiltersPartitionAllTwelveModulesWithZeroOrphans() {
        val filters = listOf(
            EducationalContentRepository.FILTER_TREE_MERGE,
            EducationalContentRepository.FILTER_BLOODLINE_LAW,
            EducationalContentRepository.FILTER_ADOPTION_RECORDS,
            EducationalContentRepository.FILTER_PLAY_EXPORT
        )

        val seenIds = mutableListOf<Int>()
        for (filter in filters) {
            val filtered = EducationalContentRepository.getModulesForFilter(filter)
            assertTrue("Filter $filter must not be empty", filtered.isNotEmpty())
            seenIds.addAll(filtered.map { it.id })
        }

        assertEquals("Every module must belong to exactly one topic chip", 12, seenIds.size)
        assertEquals((1..12).toSet(), seenIds.toSet())
    }

    @Test
    fun kamagAnakDictionaryHasEighteenTermsIncludingNewAdditions() {
        val terms = EducationalContentRepository.getKamagAnakDictionary()
        assertEquals(18, terms.size)

        val names = terms.map { it.tagalogTerm }
        for (required in listOf("Biyenan", "Manugang", "Apo", "Ampon", "Kapatid sa Labas")) {
            assertTrue("Dictionary must contain $required", names.contains(required))
        }
    }

    @Test
    fun curriculumContainsNoOutdatedJargonOrStaleLegendText() {
        val allText = EducationalContentRepository.getAllModules().joinToString("\n") { m ->
            buildString {
                append(m.title).append('\n').append(m.tagline).append('\n').append(m.summary).append('\n')
                m.detailedSections.forEach { s ->
                    append(s.heading).append('\n')
                    s.paragraphs.forEach { append(it).append('\n') }
                    s.bulletPoints.forEach { append(it).append('\n') }
                }
            }
        }

        assertFalse("Must not claim married partners are green highlight", allText.contains("Green Highlight: Married", ignoreCase = true))
        assertFalse("Must not contain raw Ahnentafel jargon", allText.contains("Ahnentafel", ignoreCase = true))
        assertFalse("Must not contain outdated UNMARRIED · PROHIBITED badge", allText.contains("UNMARRIED · PROHIBITED", ignoreCase = true))
        assertTrue("Must teach NON-MARITAL · ART. 38 badge", allText.contains("NON-MARITAL · ART. 38"))
        assertTrue("Must teach RA 11642 adoption", allText.contains("RA 11642"))
        assertTrue("Must teach KinClash trivia", allText.contains("KinClash"))
    }

    @Test
    fun allQuickAssistPayloadsTargetValidModuleIds() {
        val validIds = EducationalContentRepository.getAllModules().map { it.id }.toSet()
        for (ctx in EducationalContentRepository.QuickAssistContext.values()) {
            val payload = EducationalContentRepository.getQuickAssistPayload(ctx)
            assertTrue(
                "QuickAssist $ctx points to invalid module ${payload.targetAcademyModuleId}",
                validIds.contains(payload.targetAcademyModuleId)
            )
        }
    }
}
