package com.example.btproject2

import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AdoptiveKinshipTitleTest {

    private fun buildSantosAdoptiveFixture(): List<Person> {
        val juan = Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952-01-01", spouseId = "maria")
        val maria = Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1955-01-01", spouseId = "juan")

        val carmella = Person(id = "carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1998-01-01", fatherId = "juan", motherId = "maria")
        val luna = Person(id = "luna", firstName = "Luna", lastName = "Santos", gender = "Female", birthDate = "1992-01-01", fatherId = "juan", motherId = "maria")
        val tomas = Person(id = "tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1982-01-01", fatherId = "juan", motherId = "maria")

        val francis = Person(id = "francis", firstName = "Francis", lastName = "Santos", gender = "Male", birthDate = "2018-01-01", adoptiveMotherId = "carmella")
        val darius = Person(id = "darius", firstName = "Darius", lastName = "Santos", gender = "Male", birthDate = "2020-01-01", fatherId = "tomas", motherId = "luna")
        val paolo = Person(id = "paolo", firstName = "Paolo", lastName = "Santos", gender = "Male", birthDate = "2004-01-01", fatherId = "tomas")
        val nino = Person(id = "nino", firstName = "Nino", lastName = "Santos", gender = "Male", birthDate = "2025-01-01", fatherId = "paolo")

        return listOf(juan, maria, carmella, luna, tomas, francis, darius, paolo, nino)
    }

    @Test
    fun dariusAndFrancisResolveAsAdoptiveCousinNotInLawBranch() {
        val all = buildSantosAdoptiveFixture()
        val byId = all.associateBy { it.id }

        val fromDarius = KinshipTitleHelper.resolveAllTitles(all, byId["darius"])
        assertEquals("ADOPTIVE COUSIN", fromDarius["francis"])
        assertNotEquals("IN-LAW BRANCH", fromDarius["francis"])

        val fromFrancis = KinshipTitleHelper.resolveAllTitles(all, byId["francis"])
        assertEquals("ADOPTIVE COUSIN", fromFrancis["darius"])
        assertEquals("ADOPTIVE COUSIN", fromFrancis["paolo"])
    }

    @Test
    fun ra11642Section41AdoptiveGrandparentGrandchildUncleAuntNephewWorkBidirectionally() {
        val all = buildSantosAdoptiveFixture()
        val byId = all.associateBy { it.id }

        val fromJuan = KinshipTitleHelper.resolveAllTitles(all, byId["juan"])
        assertEquals("ADOPTIVE GRANDSON", fromJuan["francis"])

        val fromTomas = KinshipTitleHelper.resolveAllTitles(all, byId["tomas"])
        assertEquals("ADOPTIVE NEPHEW", fromTomas["francis"])

        val fromFrancis = KinshipTitleHelper.resolveAllTitles(all, byId["francis"])
        assertEquals("ADOPTIVE GRANDFATHER", fromFrancis["juan"])
        assertEquals("ADOPTIVE GRANDMOTHER", fromFrancis["maria"])
        assertEquals("ADOPTIVE UNCLE", fromFrancis["tomas"])
        assertEquals("ADOPTIVE AUNT", fromFrancis["luna"])
    }

    @Test
    fun deeperAdoptiveRelativeResolvesAsAdoptiveKinWithoutBreakingBiologicalExtendedCousins() {
        val all = buildSantosAdoptiveFixture()
        val byId = all.associateBy { it.id }

        val fromNino = KinshipTitleHelper.resolveAllTitles(all, byId["nino"])
        assertEquals("ADOPTIVE KIN", fromNino["francis"])
        assertNotEquals("IN-LAW BRANCH", fromNino["francis"])

        val fromFrancis = KinshipTitleHelper.resolveAllTitles(all, byId["francis"])
        assertEquals("ADOPTIVE KIN", fromFrancis["nino"])
    }

    @Test
    fun adopterSpouseResolvesAsStepfatherAndStepsonNotAdoptedChild() {
        val carmella = Person(id = "carmella", firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1998-01-01", spouseId = "leon", marriageDate = "2016-05-20")
        val leon = Person(id = "leon", firstName = "Leon", lastName = "Cremen", gender = "Male", birthDate = "1995-01-01", spouseId = "carmella", marriageDate = "2016-05-20")
        val francis = Person(id = "francis", firstName = "Francis", lastName = "Santos", gender = "Male", birthDate = "2018-01-01", adoptiveMotherId = "carmella")
        val all = listOf(carmella, leon, francis)

        val fromLeon = KinshipTitleHelper.resolveAllTitles(all, leon)
        assertEquals("STEPSON", fromLeon["francis"])
        assertNotEquals("ADOPTED CHILD", fromLeon["francis"])

        val fromFrancis = KinshipTitleHelper.resolveAllTitles(all, francis)
        assertEquals("STEPFATHER", fromFrancis["leon"])
        assertNotEquals("IN-LAW BRANCH", fromFrancis["leon"])
    }

    @Test
    fun unmarriedCoParentRelativesWithZeroAdoptionAreNeverLabeledAdoptiveKin() {
        val tomas = Person(id = "tomas", firstName = "Tomas", lastName = "Santos", gender = "Male", birthDate = "1981-01-01")
        val lornaDad = Person(id = "lorna_dad", firstName = "Mateo", lastName = "Nunez", gender = "Male", birthDate = "1955-01-01")
        val lorna = Person(id = "lorna", firstName = "Lorna", lastName = "Nunez", gender = "Female", birthDate = "1981-01-01", fatherId = "lorna_dad")
        val lito = Person(id = "lito", firstName = "Lito", lastName = "Nunez", gender = "Male", birthDate = "1983-01-01", fatherId = "lorna_dad")
        val paolo = Person(id = "paolo", firstName = "Paolo", lastName = "Santos", gender = "Male", birthDate = "2004-01-01", fatherId = "tomas", motherId = "lorna")
        val all = listOf(tomas, lornaDad, lorna, lito, paolo)

        val fromTomas = KinshipTitleHelper.resolveAllTitles(all, tomas)
        assertEquals("CO-PARENT", fromTomas["lorna"])
        assertNotEquals("ADOPTIVE KIN", fromTomas["lorna_dad"])
        assertNotEquals("ADOPTIVE KIN", fromTomas["lito"])
    }
}
