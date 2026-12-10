package com.example.btproject2

import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.engine.RelationshipExplainer
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PedigreeCollapseDualTitleSymmetryTest {

    private fun buildOjedaPedigreeCollapseFixture(): List<Person> {
        val geo = Person(id = "geo", firstName = "Geo", lastName = "Ojeda", gender = "Male", birthDate = "1961-01-01", spouseId = "nora")
        val nora = Person(id = "nora", firstName = "Nora", lastName = "de Guzman", gender = "Female", birthDate = "1956-01-01", spouseId = "geo")

        val rizaldySr = Person(id = "rizaldy_sr", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1977-01-01", fatherId = "geo", motherId = "nora", spouseId = "jocelyn")
        val jocelyn = Person(id = "jocelyn", firstName = "Jocelyn", lastName = "Compuesto", gender = "Female", birthDate = "1977-01-01", spouseId = "rizaldy_sr")

        val rica = Person(id = "rica", firstName = "Rica", lastName = "Ojeda", gender = "Female", birthDate = "1999-01-01", fatherId = "rizaldy_sr", motherId = "jocelyn")
        val rizaldyJr = Person(id = "rizaldy_jr", firstName = "Rizaldy", lastName = "Ojeda Jr.", gender = "Male", birthDate = "2001-01-01", fatherId = "rizaldy_sr", motherId = "jocelyn", spouseId = "daniella")
        val daniella = Person(id = "daniella", firstName = "Daniella", lastName = "Reyes", gender = "Female", birthDate = "2001-01-01", spouseId = "rizaldy_jr")

        val ivan = Person(id = "ivan", firstName = "Ivan", lastName = "Ojeda", gender = "Male", birthDate = "2021-01-01", fatherId = "rizaldy_jr", motherId = "daniella")
        val feliz = Person(id = "feliz", firstName = "Feliz", lastName = "Ojeda", gender = "Female", birthDate = "2026-01-01", fatherId = "geo", motherId = "rica")
        val drake = Person(id = "drake", firstName = "Drake", lastName = "Ojeda", gender = "Male", birthDate = "2026-01-01", fatherId = "geo", motherId = "rica")

        return listOf(geo, nora, rizaldySr, jocelyn, rica, rizaldyJr, daniella, ivan, feliz, drake)
    }

    @Test
    fun interactiveTreeTitlesMatchSymmetricallyForOjedaPedigreeCollapse() {
        val all = buildOjedaPedigreeCollapseFixture()
        val byId = all.associateBy { it.id }

        // From Feliz (You):
        val fromFeliz = KinshipTitleHelper.resolveAllTitles(all, byId["feliz"])
        assertEquals("GRANDFATHER · HALF-BROTHER", fromFeliz["rizaldy_sr"])
        assertEquals("FATHER · GREAT-GRANDFATHER", fromFeliz["geo"])
        assertEquals("MOTHER · NIECE", fromFeliz["rica"])
        assertEquals("UNCLE · NEPHEW", fromFeliz["rizaldy_jr"])
        assertEquals("1ST COUSIN · GRANDNEPHEW", fromFeliz["ivan"])
        assertEquals("FULL BROTHER", fromFeliz["drake"])

        // From Drake (You):
        val fromDrake = KinshipTitleHelper.resolveAllTitles(all, byId["drake"])
        assertEquals("GRANDFATHER · HALF-BROTHER", fromDrake["rizaldy_sr"])

        // Reverse directions:
        val fromGeo = KinshipTitleHelper.resolveAllTitles(all, byId["geo"])
        assertEquals("DAUGHTER · GREAT-GRANDDAUGHTER", fromGeo["feliz"])
        assertEquals("SON · GREAT-GRANDSON", fromGeo["drake"])

        val fromRizaldySr = KinshipTitleHelper.resolveAllTitles(all, byId["rizaldy_sr"])
        assertEquals("HALF-SISTER · GRANDDAUGHTER", fromRizaldySr["feliz"])
        assertEquals("HALF-BROTHER · GRANDSON", fromRizaldySr["drake"])

        val fromRizaldyJr = KinshipTitleHelper.resolveAllTitles(all, byId["rizaldy_jr"])
        assertEquals("AUNT · NIECE", fromRizaldyJr["feliz"])

        val fromIvan = KinshipTitleHelper.resolveAllTitles(all, byId["ivan"])
        assertEquals("GREAT-AUNT · 1ST COUSIN", fromIvan["feliz"])
    }

    @Test
    fun bloodlineTracingNaturalSummaryMatchesInteractiveTreeDualRoles() {
        val all = buildOjedaPedigreeCollapseFixture()
        val byId = all.associateBy { it.id }
        val tracer = BloodlineTracer()

        // 1. Geo -> Feliz (4th Gen Explorer screenshot case!)
        val geoToFeliz = tracer.trace("geo", "feliz", byId)
        val geoToFelizSum = RelationshipExplainer.buildNaturalSummary(geoToFeliz)
        assertEquals("Daughter · Great-Granddaughter", geoToFelizSum.shortRoleOfTarget)
        assertTrue(geoToFelizSum.routesLabel.contains("Overlap"))
        assertTrue(geoToFelizSum.twoWayRole.contains("Father & Great-Grandfather"))
        assertTrue(geoToFelizSum.twoWayRole.contains("Daughter & Great-Granddaughter"))
        assertEquals(62.5, geoToFeliz.sharedBloodPercentage, 0.01)

        // 2. Geo -> Drake
        val geoToDrake = tracer.trace("geo", "drake", byId)
        val geoToDrakeSum = RelationshipExplainer.buildNaturalSummary(geoToDrake)
        assertEquals("Son · Great-Grandson", geoToDrakeSum.shortRoleOfTarget)

        // 3. Feliz -> Rizaldy Sr. (Grandfather · Half-Brother, 50% blood!)
        val felizToRizaldySr = tracer.trace("feliz", "rizaldy_sr", byId)
        val felizToRizaldySrSum = RelationshipExplainer.buildNaturalSummary(felizToRizaldySr)
        assertEquals("Grandfather · Half-Brother", felizToRizaldySrSum.shortRoleOfTarget)
        assertEquals(50.0, felizToRizaldySr.sharedBloodPercentage, 0.01)
        assertTrue(felizToRizaldySrSum.routesLabel.contains("Overlap"))
        assertTrue(felizToRizaldySrSum.plainStory.contains("pedigree collapse", ignoreCase = true))

        // 4. Feliz -> Geo (Father · Great-Grandfather)
        val felizToGeo = tracer.trace("feliz", "geo", byId)
        val felizToGeoSum = RelationshipExplainer.buildNaturalSummary(felizToGeo)
        assertEquals("Father · Great-Grandfather", felizToGeoSum.shortRoleOfTarget)

        // 5. Feliz -> Rizaldy Jr. (Uncle · Nephew)
        val felizToRizaldyJr = tracer.trace("feliz", "rizaldy_jr", byId)
        val felizToRizaldyJrSum = RelationshipExplainer.buildNaturalSummary(felizToRizaldyJr)
        assertTrue(
            "Expected dual Uncle/Nephew role, got: ${felizToRizaldyJrSum.shortRoleOfTarget}",
            felizToRizaldyJrSum.shortRoleOfTarget.contains("Uncle") && felizToRizaldyJrSum.shortRoleOfTarget.contains("Nephew")
        )

        // 6. Feliz -> Drake (Full Siblings stay clean 'Full Brother' on pill while story explains overlap!)
        val felizToDrake = tracer.trace("feliz", "drake", byId)
        val felizToDrakeSum = RelationshipExplainer.buildNaturalSummary(felizToDrake)
        assertEquals("Full Brother", felizToDrakeSum.shortRoleOfTarget)
    }

    @Test
    fun normalNonCollapseFamilyKeepsCleanSingleRoleTitlesEverywhere() {
        val gp1 = Person(id = "gp1", firstName = "Carlos", lastName = "Cruz", gender = "Male", birthDate = "1950-01-01", spouseId = "gp2")
        val gp2 = Person(id = "gp2", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1952-01-01", spouseId = "gp1")
        val dad = Person(id = "dad", firstName = "Marco", lastName = "Cruz", gender = "Male", birthDate = "1975-01-01", fatherId = "gp1", motherId = "gp2", spouseId = "mom")
        val mom = Person(id = "mom", firstName = "Rosa", lastName = "Lim", gender = "Female", birthDate = "1977-01-01", spouseId = "dad")
        val uncle = Person(id = "uncle", firstName = "Luis", lastName = "Cruz", gender = "Male", birthDate = "1978-01-01", fatherId = "gp1", motherId = "gp2")
        val child1 = Person(id = "c1", firstName = "Ana", lastName = "Cruz", gender = "Female", birthDate = "2000-01-01", fatherId = "dad", motherId = "mom")
        val child2 = Person(id = "c2", firstName = "Ben", lastName = "Cruz", gender = "Male", birthDate = "2002-01-01", fatherId = "dad", motherId = "mom")
        val cousin = Person(id = "csn", firstName = "Lea", lastName = "Cruz", gender = "Female", birthDate = "2003-01-01", fatherId = "uncle")

        val all = listOf(gp1, gp2, dad, mom, uncle, child1, child2, cousin)
        val byId = all.associateBy { it.id }

        val fromAna = KinshipTitleHelper.resolveAllTitles(all, child1)
        assertEquals("FATHER", fromAna["dad"])
        assertEquals("GRANDFATHER", fromAna["gp1"])
        assertEquals("UNCLE", fromAna["uncle"])
        assertEquals("FULL BROTHER", fromAna["c2"])
        assertEquals("COUSIN", fromAna["csn"])

        val tracer = BloodlineTracer()
        val anaToGp = RelationshipExplainer.buildNaturalSummary(tracer.trace("c1", "gp1", byId))
        assertEquals("Grandfather", anaToGp.shortRoleOfTarget)
        assertFalse(anaToGp.routesLabel.contains("Overlap"))

        val anaToBen = RelationshipExplainer.buildNaturalSummary(tracer.trace("c1", "c2", byId))
        assertEquals("Full Brother", anaToBen.shortRoleOfTarget)
        assertFalse(anaToBen.routesLabel.contains("Overlap"))
    }
}
