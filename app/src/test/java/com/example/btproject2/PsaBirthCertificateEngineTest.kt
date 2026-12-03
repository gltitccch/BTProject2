package com.example.btproject2

import com.example.btproject2.engine.PsaBirthCertificateEngine
import com.example.btproject2.models.Person
import com.example.btproject2.utils.KinTraceCryptoEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PsaBirthCertificateEngineTest {

    private val cleanForm102Text = """
        REPUBLIC OF THE PHILIPPINES
        OFFICE OF THE CIVIL REGISTRAR GENERAL
        MUNICIPAL FORM NO. 102   REGISTRY NO. 1994-04819
        CERTIFICATE OF LIVE BIRTH
        1. NAME: BEATRICE BENNETT RUSSELL
        2. SEX: FEMALE
        3. DATE OF BIRTH: 14 JUN 1994
        4. PLACE OF BIRTH: MARIKINA CITY, METRO MANILA
        5a. TYPE OF BIRTH: SINGLE
        5c. BIRTH ORDER: 2ND
        6/7. MOTHER: MARGARET HAYES BENNETT
        13/16. FATHER: GEORGE VANCE RUSSELL
    """.trimIndent()

    @Test
    fun parseOcrText_validForm102_extractsAllCoreOptionalAndBirthOrderFields() {
        val parsed = PsaBirthCertificateEngine.parseOcrText(cleanForm102Text)
        assertTrue(parsed.isForm102Document)
        assertEquals("1994-04819", parsed.registryNumber)
        assertEquals("Beatrice", parsed.childFirstName)
        assertEquals("Bennett", parsed.childMiddleName)
        assertEquals("Russell", parsed.childLastName)
        assertEquals("Female", parsed.sex)
        assertEquals("1994-06-14", parsed.birthDateIso)
        assertTrue(parsed.birthPlace.contains("MARIKINA", ignoreCase = true))
        assertEquals("Single", parsed.birthType)
        assertEquals(2, parsed.birthOrder)
        assertTrue(parsed.motherFullName.contains("Margaret", ignoreCase = true))
        assertTrue(parsed.fatherFullName.contains("George", ignoreCase = true))
    }

    @Test
    fun parseOcrText_randomSelfieOrReunionPhoto_blocksFakeVerification() {
        val fakeText = """
            RUSSELL CLAN REUNION 2026
            HAPPY BIRTHDAY LOLO ARTHUR!
            MARCH 18 AT MARIKINA PARK
        """.trimIndent()
        val parsed = PsaBirthCertificateEngine.parseOcrText(fakeText)
        assertFalse(parsed.isForm102Document)
        assertEquals("RUSSELL CLAN REUNION 2026", parsed.rawSnippet)

        val report = PsaBirthCertificateEngine.crossCheck(
            treeFirstName = "Leo",
            treeLastName = "Russell",
            treeSex = "Male",
            treeBirthDate = "2016-05-10",
            parsed = parsed
        )
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.NOT_FORM_102, report.outcome)
    }

    @Test
    fun crossCheck_emptyDraft_returnsAutoFillReady() {
        val parsed = PsaBirthCertificateEngine.parseOcrText(cleanForm102Text)
        val report = PsaBirthCertificateEngine.crossCheck(
            treeFirstName = "",
            treeLastName = "",
            treeSex = "Male",
            treeBirthDate = "",
            parsed = parsed
        )
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.AUTO_FILL_READY, report.outcome)
    }

    @Test
    fun crossCheck_exactCoreMatch_verifiesCleanlyEvenWhenOptionalFieldsBlank() {
        val parsed = PsaBirthCertificateEngine.parseOcrText(cleanForm102Text)
        val report = PsaBirthCertificateEngine.crossCheck(
            treeFirstName = "Beatrice",
            treeLastName = "Russell",
            treeSex = "Female",
            treeBirthDate = "1994-06-14",
            parsed = parsed
        )
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT, report.outcome)
    }

    @Test
    fun crossCheck_kalungsodVsKalungsodd_triggersRa9048MinorTypoReview() {
        val typoCert = """
            MUNICIPAL FORM NO. 102   REGISTRY NO. 1996-02104
            CERTIFICATE OF LIVE BIRTH
            1. NAME: MARK HAYES KALUNGSODD
            2. SEX: MALE
            3. DATE OF BIRTH: 18 MAR 1996
        """.trimIndent()
        val parsed = PsaBirthCertificateEngine.parseOcrText(typoCert)
        val report = PsaBirthCertificateEngine.crossCheck(
            treeFirstName = "Mark",
            treeLastName = "Kalungsod",
            treeSex = "Male",
            treeBirthDate = "1996-03-18",
            parsed = parsed
        )
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.MINOR_TYPO_REVIEW, report.outcome)
        assertNotNull(report.minorTypoField)
        assertEquals("lastName", report.minorTypoField!!.fieldKey)
        assertEquals("Kalungsod", report.minorTypoField!!.treeValue)
        assertEquals("Kalungsodd", report.minorTypoField!!.certValue)
        assertEquals(1, report.minorTypoField!!.editDistance)

        val note = PsaBirthCertificateEngine.formatClericalTypoNote(report.minorTypoField!!, parsed.registryNumber)
        assertTrue(note.contains("Kalungsodd"))
        assertTrue(note.contains("RA 9048"))
    }

    @Test
    fun crossCheck_differentPersonOrBirthYear_blocksAsHardMismatch() {
        val wrongPersonCert = """
            MUNICIPAL FORM NO. 102   REGISTRY NO. 1992-00841
            CERTIFICATE OF LIVE BIRTH
            1. NAME: JUAN HAYES KALUNGSOD
            2. SEX: MALE
            3. DATE OF BIRTH: 04 NOV 1992
        """.trimIndent()
        val parsed = PsaBirthCertificateEngine.parseOcrText(wrongPersonCert)
        val report = PsaBirthCertificateEngine.crossCheck(
            treeFirstName = "Mark",
            treeLastName = "Kalungsod",
            treeSex = "Male",
            treeBirthDate = "1996-03-18",
            parsed = parsed
        )
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.HARD_MISMATCH, report.outcome)
        assertTrue(report.hardMismatchFields.any { it.fieldKey == "firstName" })
        assertTrue(report.hardMismatchFields.any { it.fieldKey == "birthDate" })
    }

    @Test
    fun matchExistingParents_suggestsMatchingTreeParents() {
        val parsed = PsaBirthCertificateEngine.parseOcrText(cleanForm102Text)
        val george = Person(id = "f1", firstName = "George", lastName = "Russell", gender = "Male")
        val margaret = Person(id = "m1", firstName = "Margaret", lastName = "Bennett", maidenName = "Bennett", gender = "Female")
        val suggested = PsaBirthCertificateEngine.matchExistingParents(parsed, listOf(george, margaret))
        assertEquals("f1", suggested.father?.id)
        assertEquals("m1", suggested.mother?.id)
    }

    @Test
    fun cryptoEngine_encryptsAndDecryptsPsaRegistryAndSpellingNote() {
        val person = Person(
            id = "p1",
            treeId = "tree_russell_2026",
            firstName = "Mark",
            lastName = "Kalungsod",
            birthCertVerificationStatus = "VERIFIED_TYPO_KEPT",
            birthCertRegistryNo = "1996-02104",
            birthCertSpellingNote = "PSA Form 102 lists last name as \"Kalungsodd\" (RA 9048)"
        )
        val encrypted = KinTraceCryptoEngine.encryptPersonForCloud(person)
        assertTrue(KinTraceCryptoEngine.isEncrypted(encrypted.birthCertRegistryNo))
        assertTrue(KinTraceCryptoEngine.isEncrypted(encrypted.birthCertSpellingNote))
        val decrypted = KinTraceCryptoEngine.decryptPersonFromCloud(encrypted)
        assertEquals("1996-02104", decrypted.birthCertRegistryNo)
        assertEquals(person.birthCertSpellingNote, decrypted.birthCertSpellingNote)
        assertTrue(decrypted.isBirthCertVerified())
    }

    @Test
    fun parseOcrText_realPsaMarriageCertificateForm97_blockedAsWrongForm() {
        val marriageText = """
            Municipal Form No. 97
            Republic of the Philippines
            OFFICE OF THE CIVIL REGISTRAR GENERAL
            CERTIFICATE OF MARRIAGE
            Province Pangasinan   Registry No. 2018-157
            City/Municipality San Fabian
            HUSBAND   WIFE
            1. Name of Contracting Parties   JEFFRY LEONES PALLAS   ABEGAIL EMPERADOR CORPUZ
            2a. Date of Birth   29 July 1981   8 December 1986
            3. Place of Birth   San Fabian, Pangasinan   San Jacinto, Pangasinan
            10. Maiden Name of Mother   LEONORA JAVIER LEONES   VIOLETA AGSAOAY EMPERADOR
            15. Place of Marriage   Nibaleo Resort, San Fabian, Pangasinan
            16. Date of Marriage   4 April 2018
            Philippine Statistics Authority
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(marriageText)
        assertFalse(parsed.isForm102Document)
        assertEquals("MARRIAGE_FORM_97", parsed.wrongFormType)

        val report = PsaBirthCertificateEngine.crossCheck("", "", "Male", "", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.WRONG_PSA_FORM, report.outcome)
        assertTrue(report.headline.contains("Marriage", ignoreCase = true))
    }

    @Test
    fun parseOcrText_real1965RedactedSecpaForm102_extractsReadableFieldsButRefusesVerified() {
        val real1965Secpa = """
            Municipal Form No. 102 (Revised January 1993)
            Republic of the Philippines
            OFFICE OF THE CIVIL REGISTRAR GENERAL
            CERTIFICATE OF LIVE BIRTH
            Province BATANGAS   Registry No.
            City/Municipality BALETE   1965-2397
            1. NAME   (First)   (Middle)   (Last)
            XXXXX   XXXX   XXXXX
            2. SEX   3. DATE OF BIRTH
            ___ 1 Male   X 2 Female   (day) (month) (year)
            18   DECEMBER   1965
            4. PLACE OF BIRTH   (Name of Hospital/Clinic/Institution/House No., Street, Barangay)   (City/Municipality)   (Province)
            BRGY. PALIGAWAN   BALETE   BATANGAS
            5a. TYPE OF BIRTH   B. IF MULTIPLE BIRTH, CHILD WAS
            X Single   ___ Twin   ___ Triplets, etc.   X 1 First   ___ 2 Second
            C. BIRTH ORDER   (Live Birth and fetal deaths including this delivery) (First, second, third, etc.)
            1ST   35.00 grams
            6. MAIDEN NAME   (First)   (Middle)   (Last)
            XXXXX   XXXXXX   XXX
            13. NAME   (First)   (Middle)   (Last)
            XXXXX   XXXXX
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(real1965Secpa)
        assertTrue(parsed.isForm102Document)
        assertEquals("1965-2397", parsed.registryNumber)
        assertEquals("Female", parsed.sex)
        assertEquals("1965-12-18", parsed.birthDateIso)
        assertTrue(parsed.birthPlace.contains("Balete", ignoreCase = true))
        assertEquals("Single", parsed.birthType)
        assertEquals(1, parsed.birthOrder)
        assertTrue(parsed.nameAppearsRedacted)
        assertFalse(parsed.hasReadableCoreName())

        // Must NOT grant AUTO_FILL_READY or VERIFIED_EXACT when name is redacted!
        val draftReport = PsaBirthCertificateEngine.crossCheck("", "", "Male", "", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.PARTIAL_UNREADABLE, draftReport.outcome)

        val profileReport = PsaBirthCertificateEngine.crossCheck("Aria", "Russell", "Female", "2019-11-25", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.PARTIAL_UNREADABLE, profileReport.outcome)
    }

    @Test
    fun parseOcrText_realUnredactedBoxedSecpaForm102_verifiesCleanly() {
        val realBoxedSecpa = """
            Municipal Form No. 102 (Revised January 1993)
            Republic of the Philippines
            OFFICE OF THE CIVIL REGISTRAR GENERAL
            CERTIFICATE OF LIVE BIRTH
            Province BATANGAS   Registry No.
            City/Municipality BALETE   1965-2397
            1. NAME   (First)   (Middle)   (Last)
            MARIA   SANTOS   REYES
            2. SEX   3. DATE OF BIRTH
            ___ 1 Male   X 2 Female   (day) (month) (year)
            18   DECEMBER   1965
            4. PLACE OF BIRTH   (Name of Hospital/Clinic/Institution) (City/Municipality) (Province)
            BRGY. PALIGAWAN   BALETE   BATANGAS
            5a. TYPE OF BIRTH
            X Single   ___ Twin   ___ Triplets, etc.
            C. BIRTH ORDER (First, second, third, etc.)
            1ST
            6. MAIDEN NAME   (First)   (Middle)   (Last)
            ELENA   CRUZ   SANTOS
            13. NAME   (First)   (Middle)   (Last)
            ROBERTO   LOPEZ   REYES
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(realBoxedSecpa)
        assertTrue(parsed.isForm102Document)
        assertEquals("Maria", parsed.childFirstName)
        assertEquals("Santos", parsed.childMiddleName)
        assertEquals("Reyes", parsed.childLastName)
        assertEquals("Female", parsed.sex)
        assertEquals("1965-12-18", parsed.birthDateIso)
        assertEquals("Elena Cruz Santos", parsed.motherFullName)
        assertEquals("Roberto Lopez Reyes", parsed.fatherFullName)

        val report = PsaBirthCertificateEngine.crossCheck("Maria", "Reyes", "Female", "1965-12-18", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT, report.outcome)
    }

    @Test
    fun parseOcrText_noisy1965ParentLabels_neverLeakedAsParentNames() {
        val noisy1965 = """
            Municipal Form No. 102
            Republic of the Philippines
            CERTIFICATE OF LIVE BIRTH
            Registry No.
            1965-2397
            1. NAME (First) (Middle) (Last)
            XXXXX IIII XXXXX
            6. MAIDEN NAME (First) (Middle) (Last)
            7.ctzenship D. Relicion
            13. NAME (First) (Middle) (Last)
            14.citizenship 15. Relcion Acmae Catsclio
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(noisy1965)
        assertTrue(parsed.isForm102Document)
        assertEquals("1965-2397", parsed.registryNumber)
        assertEquals("", parsed.motherFullName)
        assertEquals("", parsed.fatherFullName)
        assertFalse(parsed.hasReadableCoreName())
    }

    @Test
    fun parseOcrText_modern2007SecpaWithCompoundSurnameAndNewItemNumbers_verifiesCleanly() {
        val modern2007 = """
            Municipal Form No. 102 (Revised August 2007)
            Republic of the Philippines
            OFFICE OF THE CIVIL REGISTRAR GENERAL
            CERTIFICATE OF LIVE BIRTH
            Province METRO MANILA   Registry No. 2003-14821
            City/Municipality MARIKINA CITY
            CHILD 1. NAME   (First)   (Middle)   (Last)
            JUAN   SANTOS   DE LA CRUZ
            2. SEX (Male/Female)   3. DATE OF BIRTH (Day) (Month) (Year)
            MALE   15   OCTOBER   2003
            4. PLACE OF BIRTH (Name of Hospital/Clinic/Institution) (City/Municipality) (Province)
            AMANG RODRIGUEZ MEDICAL CENTER   MARIKINA CITY   METRO MANILA
            5a. TYPE OF BIRTH
            X 1 Single   2 Twin   3 Triplet, etc.
            5c. BIRTH ORDER (live births and fetal deaths including this delivery)
            2ND
            7. MAIDEN NAME   (First)   (Middle)   (Last)
            TERESITA   REYES   SANTOS
            8. CITIZENSHIP   9. RELIGION
            FILIPINO   ROMAN CATHOLIC
            14. NAME   (First)   (Middle)   (Last)
            ROBERTO   MENDOZA   DE LA CRUZ
            15. CITIZENSHIP   16. RELIGION
            FILIPINO   ROMAN CATHOLIC
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(modern2007)
        assertTrue(parsed.isForm102Document)
        assertEquals("2003-14821", parsed.registryNumber)
        assertEquals("Juan", parsed.childFirstName)
        assertEquals("Santos", parsed.childMiddleName)
        assertEquals("De La Cruz", parsed.childLastName)
        assertEquals("Male", parsed.sex)
        assertEquals("2003-10-15", parsed.birthDateIso)
        assertEquals("Teresita Reyes Santos", parsed.motherFullName)
        assertEquals("Roberto Mendoza De La Cruz", parsed.fatherFullName)

        val report = PsaBirthCertificateEngine.crossCheck("Juan", "De La Cruz", "Male", "2003-10-15", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT, report.outcome)
    }

    @Test
    fun parseOcrText_tiltedPhotoMultiLineTwoWordFirstNameAndMarginArtifact_readsFullName() {
        val tiltedMultiLine = """
            Municipal Form No. 102
            Republic of the Philippines
            CERTIFICATE OF LIVE BIRTH
            Province RIZAL   Registry No. 2004-08912
            City/Municipality ANTIPOLO CITY
            1. NAME
            (First) (Middle) (Last)
            C ACKERLEY GABRIEL
            CREMEN
            DOROMAL 41
            2. SEX (Male/Female)
            MALE
            3. DATE OF BIRTH
            09 MAY 2004
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(tiltedMultiLine)
        assertTrue(parsed.isForm102Document)
        assertEquals("Ackerley Gabriel", parsed.childFirstName)
        assertEquals("Cremen", parsed.childMiddleName)
        assertEquals("Doromal", parsed.childLastName)
        assertEquals("Male", parsed.sex)
        assertEquals("2004-05-09", parsed.birthDateIso)
        assertTrue(parsed.hasReadableCoreName())

        val report = PsaBirthCertificateEngine.crossCheck("Ackerley Gabriel", "Doromal", "Male", "2004-05-09", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT, report.outcome)
    }

    @Test
    fun parseOcrText_columnByColumnSubLabels_spansPastFiveLinesCleanly() {
        val columnByColumn = """
            Municipal Form No. 102 (Revised August 2007)
            Republic of the Philippines
            CERTIFICATE OF LIVE BIRTH
            Province METRO MANILA   Registry No. 2002-55109
            City/Municipality MARIKINA CITY
            1. NAME
            (First)
            RENZY
            (Middle)
            ADRA
            (Last)
            BUGARIN
            2. SEX (Male/Female)
            MALE
            3. DATE OF BIRTH
            22 NOVEMBER 2002
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(columnByColumn)
        assertTrue(parsed.isForm102Document)
        assertEquals("Renzy", parsed.childFirstName)
        assertEquals("Adra", parsed.childMiddleName)
        assertEquals("Bugarin", parsed.childLastName)
        assertEquals("Male", parsed.sex)
        assertEquals("2002-11-22", parsed.birthDateIso)
        assertTrue(parsed.hasReadableCoreName())
    }

    @Test
    fun parseOcrText_inlineWithoutColonAndNameAboveSubLabels_bothExtractCleanly() {
        val inlineNoColon = """
            Municipal Form No. 102
            CERTIFICATE OF LIVE BIRTH
            1. NAME RENZY ADRA BUGARIN
            2. SEX (Male/Female)
            MALE
            3. DATE OF BIRTH
            22 NOV 2002
        """.trimIndent()
        val parsedInline = PsaBirthCertificateEngine.parseOcrText(inlineNoColon)
        assertEquals("Renzy", parsedInline.childFirstName)
        assertEquals("Adra", parsedInline.childMiddleName)
        assertEquals("Bugarin", parsedInline.childLastName)

        val aboveSubLabels = """
            Municipal Form No. 102
            CERTIFICATE OF LIVE BIRTH
            City/Municipality MARIKINA CITY
            RENZY ADRA BUGARIN
            (First) (Middle) (Last)
            2. SEX (Male/Female)
            MALE
        """.trimIndent()
        val parsedAbove = PsaBirthCertificateEngine.parseOcrText(aboveSubLabels)
        assertEquals("Renzy", parsedAbove.childFirstName)
        assertEquals("Adra", parsedAbove.childMiddleName)
        assertEquals("Bugarin", parsedAbove.childLastName)
    }

    @Test
    fun parseOcrText_faintDroppedItem1Labels_recoversViaHeaderToSexStructuralZone() {
        val droppedItem1Label = """
            Municipal Form No. 102
            Republic of the Philippines
            OFFICE OF THE CIVIL REGISTRAR GENERAL
            CERTIFICATE OF LIVE BIRTH
            Province METRO MANILA   Registry No.
            City/Municipality QUEZON CITY
            2001-77321
            MARIA CLARA
            DEL ROSARIO
            SANTOS
            2. SEX (Male/Female)
            FEMALE
            3. DATE OF BIRTH
            12 MARCH 2001
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(droppedItem1Label)
        assertTrue(parsed.isForm102Document)
        assertEquals("Maria Clara", parsed.childFirstName)
        assertEquals("Del Rosario", parsed.childMiddleName)
        assertEquals("Santos", parsed.childLastName)
        assertEquals("Female", parsed.sex)
        assertEquals("2001-03-12", parsed.birthDateIso)
        assertTrue(parsed.hasReadableCoreName())
    }

    @Test
    fun parseOcrText_romanNumeralSuffixIII_neverFalselyFlaggedAsRedacted() {
        val suffixCert = """
            Municipal Form No. 102
            CERTIFICATE OF LIVE BIRTH
            1. NAME (First) (Middle) (Last)
            JOSE SANTOS
            RIZAL III
            2. SEX (Male/Female)
            MALE
            3. DATE OF BIRTH
            19 JUNE 1998
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(suffixCert)
        assertFalse(parsed.nameAppearsRedacted)
        assertTrue(parsed.hasReadableCoreName())
        assertEquals("Jose", parsed.childFirstName)
        assertEquals("Santos", parsed.childMiddleName)
        assertEquals("Rizal", parsed.childLastName)
        assertEquals("III", parsed.childSuffix)
    }

    @Test
    fun mergeWithIdentityZoomPass_rescuesFaintPass1NameWhilePreservingRedactionGuard() {
        // Pass 1: full-page SECPA detected Form 102 + parents + birth place, but Item 1 Name was too faint
        val pass1Raw = """
            Municipal Form No. 102 (Revised August 2007)
            Republic of the Philippines
            CERTIFICATE OF LIVE BIRTH
            Province METRO MANILA   Registry No. 2002-55109
            City/Municipality MARIKINA CITY
            1. NAME (First) (Middle) (Last)
            2. SEX (Male/Female)
            3. DATE OF BIRTH
            4. PLACE OF BIRTH
            MARIKINA VALLEY MEDICAL CENTER MARIKINA CITY
            7. MAIDEN NAME (First) (Middle) (Last)
            LOURDES SANTOS ADRA
            14. NAME (First) (Middle) (Last)
            RAMON CRUZ BUGARIN
        """.trimIndent()

        val pass1 = PsaBirthCertificateEngine.parseOcrText(pass1Raw)
        assertTrue(pass1.isForm102Document)
        assertFalse(pass1.hasReadableCoreName())
        assertEquals(
            PsaBirthCertificateEngine.MatchOutcome.PARTIAL_UNREADABLE,
            PsaBirthCertificateEngine.crossCheck("Renzy", "Bugarin", "Male", "2002-11-22", pass1).outcome
        )

        // Pass 2A: 2.4x zoomed & ink-boosted Item 1-4 crop cleanly reads Name, Sex, and Birth Date!
        val zoomedBandRaw = """
            1. NAME (First) (Middle) (Last)
            RENZY ADRA BUGARIN
            2. SEX (Male/Female)
            MALE
            3. DATE OF BIRTH
            22 NOVEMBER 2002
        """.trimIndent()

        val merged = PsaBirthCertificateEngine.mergeWithIdentityZoomPass(pass1, zoomedBandRaw)
        assertTrue(merged.hasReadableCoreName())
        assertEquals("Renzy", merged.childFirstName)
        assertEquals("Adra", merged.childMiddleName)
        assertEquals("Bugarin", merged.childLastName)
        assertEquals("Male", merged.sex)
        assertEquals("2002-11-22", merged.birthDateIso)
        // Full-page Pass 1 details (mother, father, birth place, registry no) are preserved!
        assertEquals("2002-55109", merged.registryNumber)
        assertEquals("Lourdes Santos Adra", merged.motherFullName)
        assertEquals("Ramon Cruz Bugarin", merged.fatherFullName)

        val finalReport = PsaBirthCertificateEngine.crossCheck("Renzy", "Bugarin", "Male", "2002-11-22", merged)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT, finalReport.outcome)

        // Safety check: if Pass 2A zoomed strip reveals XXXXX redaction, it MUST stay PARTIAL_UNREADABLE!
        val redactedZoomBand = """
            1. NAME (First) (Middle) (Last)
            XXXXX XXXX XXXXX
            2. SEX (Male/Female)
            MALE
        """.trimIndent()
        val mergedRedacted = PsaBirthCertificateEngine.mergeWithIdentityZoomPass(pass1, redactedZoomBand)
        assertTrue(mergedRedacted.nameAppearsRedacted)
        assertFalse(mergedRedacted.hasReadableCoreName())
        assertEquals(
            PsaBirthCertificateEngine.MatchOutcome.PARTIAL_UNREADABLE,
            PsaBirthCertificateEngine.crossCheck("Renzy", "Bugarin", "Male", "2002-11-22", mergedRedacted).outcome
        )
    }

    @Test
    fun parseOcrText_garbledOcrgSidebarAndMiddieHeader_neverFalselyTriggersHardMismatchAndAllowsZoomRescue() {
        // Exact real-world failure pattern from a 1993/2003 PSA Form 102 screenshot
        val garbledPass1Raw = """
            Municipal Form No. 102 (Revised January 1993)
            Republic of the Philippines
            OFFICE OF THE CIVIL REGISTRAR GENERAL
            CERTIFICATE OF LIVE BIRTH
            Province METRO MANILA   Registry No. 2003-99102
            1. NAME (First) Middie (Last) For Ocag U8e Oly
            Akilky
            2. SEX   3. DATE OF BIRTH
        """.trimIndent()

        val pass1 = PsaBirthCertificateEngine.parseOcrText(garbledPass1Raw)
        assertTrue(pass1.isForm102Document)
        assertFalse("Garbled header noise 'Middie For Ocag U8e Oly Akilky' must NOT pass as a readable core name", pass1.hasReadableCoreName())
        // Must report PARTIAL_UNREADABLE (not falsely accuse user of uploading a stranger's certificate!)
        assertEquals(
            PsaBirthCertificateEngine.MatchOutcome.PARTIAL_UNREADABLE,
            PsaBirthCertificateEngine.crossCheck("Ackerley Gabriel", "Doromal", "Male", "2003-12-13", pass1).outcome
        )

        // When 2.8x zoomed crop cleanly reads the left-side Item 1-3 strip without OCRG sidebar
        val zoomedCleanBand = """
            1. NAME (First) Middie (Last)
            ACKERLEY GABRIEL CREMEN DOROMAL
            2. SEX   3. DATE OF BIRTH
            X 1 Male   13 DECEMBER 2003
        """.trimIndent()

        val rescued = PsaBirthCertificateEngine.mergeWithIdentityZoomPass(pass1, zoomedCleanBand)
        assertTrue(rescued.hasReadableCoreName())
        assertEquals("Ackerley Gabriel", rescued.childFirstName)
        assertEquals("Cremen", rescued.childMiddleName)
        assertEquals("Doromal", rescued.childLastName)
        assertEquals("Male", rescued.sex)
        assertEquals("2003-12-13", rescued.birthDateIso)

        assertEquals(
            PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT,
            PsaBirthCertificateEngine.crossCheck("Ackerley Gabriel", "Doromal", "Male", "2003-12-13", rescued).outcome
        )
    }

    @Test
    fun parseOcrText_modernSecpaBrenSheet_recognizedAsForm102AndNeverBlockedAsUnrelated() {
        // Exact real-world ML Kit text from Screenshot 1 (full-page PSA SECPA sheet with tiny microfilm header)
        val brenOnlyFullPage = """
            DocumentanaSap fax Paid
            STA TISTIC
            005805-B05DC02-4 BReN
            Page 1
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(brenOnlyFullPage)
        assertTrue("BReN + SECPA stamp MUST be recognized as a genuine PSA Form 102 Birth Certificate", parsed.isForm102Document)
        assertEquals("BReN 005805-B05DC02-4", parsed.registryNumber)
        assertFalse("Without readable Item 1 name, must NOT rubber-stamp Verified", parsed.hasReadableCoreName())

        val reportBeforeCrop = PsaBirthCertificateEngine.crossCheck("Ackerley Gabriel", "Doromal", "Male", "2003-12-13", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.PARTIAL_UNREADABLE, reportBeforeCrop.outcome)

        // After user crops/zooms onto the inner Form 102 top strip
        val croppedInnerStrip = """
            1. NAME (First) (Middle) (Last)
            ACKERLEY GABRIEL CREMEN DOROMAL
            2. SEX (Male/Female)   3. DATE OF BIRTH
            MALE   13 DECEMBER 2003
        """.trimIndent()
        val upgraded = PsaBirthCertificateEngine.mergeWithIdentityZoomPass(parsed, croppedInnerStrip, preferZoomedFields = true)
        assertTrue(upgraded.hasReadableCoreName())
        assertEquals("Ackerley Gabriel", upgraded.childFirstName)
        assertEquals("Doromal", upgraded.childLastName)
        assertEquals(
            PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT,
            PsaBirthCertificateEngine.crossCheck("Ackerley Gabriel", "Doromal", "Male", "2003-12-13", upgraded).outcome
        )
    }

    @Test
    fun parseOcrText_faintMicrofilmMiddiaPoputattoNoise_returnsMicrofilmCloseupNeededNotHardMismatch() {
        // Exact real-world ML Kit output from Screenshot 2 ("Middia Ackilry Gabrist Cremen Doromal Poputatto")
        val noisyMicrofilm = """
            Municipal Form No. 102
            CERTIFICATE OF LIVE BIRTH
            1. NAME
            Middia Ackilry Gabrist Cremen Doromal Poputatto
            2. SEX   3. DATE OF BIRTH
            X 1 Male   13 DECEMBER 2003
        """.trimIndent()

        val parsed = PsaBirthCertificateEngine.parseOcrText(noisyMicrofilm)
        assertTrue(parsed.isForm102Document)
        assertFalse("Noise token 'Middia' must be stripped", parsed.childFullName.contains("Middia", ignoreCase = true))
        assertFalse("Noise token 'Poputatto' must be stripped", parsed.childFullName.contains("Poputatto", ignoreCase = true))
        assertEquals("Doromal", parsed.childLastName)

        // Same person with faint microfilm ink smears -> honest MICROFILM_CLOSEUP_NEEDED (NOT false "another person"!)
        val report = PsaBirthCertificateEngine.crossCheck("Ackerley Gabriel", "Doromal", "Male", "2003-12-13", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.MICROFILM_CLOSEUP_NEEDED, report.outcome)

        // Security invariant 1: A sibling sharing surname "Doromal" MUST still be strictly HARD_MISMATCH!
        val siblingReport = PsaBirthCertificateEngine.crossCheck("Juan Carlos", "Doromal", "Male", "2003-12-13", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.HARD_MISMATCH, siblingReport.outcome)

        // Security invariant 2: Different person MUST stay strictly HARD_MISMATCH!
        val strangerReport = PsaBirthCertificateEngine.crossCheck("Maria Clara", "Santos", "Female", "1998-05-10", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.HARD_MISMATCH, strangerReport.outcome)

        // Security invariant 3: Wrong birth date MUST stay strictly HARD_MISMATCH even if surname matches!
        val wrongDateReport = PsaBirthCertificateEngine.crossCheck("Ackerley Gabriel", "Doromal", "Male", "1999-01-01", parsed)
        assertEquals(PsaBirthCertificateEngine.MatchOutcome.HARD_MISMATCH, wrongDateReport.outcome)

        // After user drags Crop Top Half and gets clean enlarged text (preferZoomedFields = true), upgrades to VERIFIED_EXACT!
        val cleanCrop = """
            1. NAME
            ACKERLEY GABRIEL CREMEN DOROMAL
            2. SEX   3. DATE OF BIRTH
            MALE   13 DEC 2003
        """.trimIndent()
        val rescan = PsaBirthCertificateEngine.mergeWithIdentityZoomPass(parsed, cleanCrop, preferZoomedFields = true)
        assertEquals(
            PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT,
            PsaBirthCertificateEngine.crossCheck("Ackerley Gabriel", "Doromal", "Male", "2003-12-13", rescan).outcome
        )
    }
}
