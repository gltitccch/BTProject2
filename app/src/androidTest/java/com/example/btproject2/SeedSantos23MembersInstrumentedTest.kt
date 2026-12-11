package com.example.btproject2

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pre-seeds the exact 23-member 4-generation baseline (2 + 6 + 11 + 4 = 23)
 * into the active `Santos Family` tree (`Cvxakujao8naxzk2dbpW`) under `newuser@kintrace.ph`
 * in live Cloud Firestore so every Adaptive Direction D flow can be tested in the real app.
 */
@RunWith(AndroidJUnit4::class)
class SeedSantos23MembersInstrumentedTest {

    companion object {
        const val SANTOS_TREE_ID = "Cvxakujao8naxzk2dbpW"
        const val SANTOS_OWNER_UID = "pLKqxyvnOZWkmFfLd4LEKtdpzZZ2"
    }

    @Test
    fun seedSantos23MemberBaseline() {
        val db = FirebaseFirestore.getInstance()
        val auth = FirebaseAuth.getInstance()
        val currentUid = auth.currentUser?.uid ?: SANTOS_OWNER_UID
        val treeId = SANTOS_TREE_ID
        val now = System.currentTimeMillis()

        // 1. Purge only members inside Santos Family (Cvxakujao8naxzk2dbpW)
        val oldQuery = Tasks.await(
            db.collection("persons")
                .whereEqualTo("treeId", treeId)
                .get()
        )
        for (chunk in oldQuery.documents.chunked(300)) {
            val delBatch = db.batch()
            chunk.forEach { delBatch.delete(it.reference) }
            Tasks.await(delBatch.commit())
        }

        fun p(
            id: String,
            firstName: String,
            middleName: String = "",
            lastName: String,
            maidenName: String = "",
            gender: String,
            birthDate: String,
            fatherId: String? = null,
            motherId: String? = null,
            spouseId: String? = null,
            maritalStatus: String = if (spouseId != null) "Married" else "Single",
            marriageDate: String = "",
            lineageRole: String = "",
            birthOrder: Int? = null
        ): Person {
            val records = if (spouseId != null && maritalStatus == "Married") {
                listOf(MarriageRecord(spouseId = spouseId, startDate = marriageDate, status = "Active"))
            } else emptyList()
            return Person(
                id = id,
                firstName = firstName,
                middleName = middleName,
                lastName = lastName,
                maidenName = maidenName,
                gender = gender,
                birthDate = birthDate,
                birthPlace = "Marikina City, Philippines",
                fatherId = fatherId,
                motherId = motherId,
                spouseId = spouseId,
                marriageRecords = records,
                treeId = treeId,
                createdBy = currentUid,
                createdAt = now,
                updatedAt = now,
                maritalStatus = maritalStatus,
                isLiving = true,
                marriageDate = marriageDate,
                lineageRole = lineageRole,
                birthOrder = birthOrder
            )
        }

        // Exact 23-member 4-generation family tree (2 + 6 + 11 + 4 = 23)
        val members = listOf(
            // ── GEN 1 (2 founders) ──
            p("s_juan", "Juan", "Reyes", "Santos", gender = "Male", birthDate = "1952-04-12", spouseId = "s_maria", marriageDate = "1974-06-15", lineageRole = "Patriarch"),
            p("s_maria", "Maria", "Cruz", "Santos", maidenName = "Cruz", gender = "Female", birthDate = "1955-08-20", spouseId = "s_juan", marriageDate = "1974-06-15", lineageRole = "Matriarch"),

            // ── GEN 2 (6 adults — 3 married branches) ──
            p("s_roberto", "Roberto", "Cruz", "Santos", gender = "Male", birthDate = "1975-03-10", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_elena", marriageDate = "1997-05-12", birthOrder = 1),
            p("s_elena", "Elena", "Diaz", "Santos", maidenName = "Cruz", gender = "Female", birthDate = "1977-07-22", spouseId = "s_roberto", marriageDate = "1997-05-12"),

            p("s_pedro", "Pedro", "Cruz", "Santos", gender = "Male", birthDate = "1978-09-14", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_clara", marriageDate = "2000-02-19", birthOrder = 2),
            p("s_clara", "Clara", "Villanueva", "Santos", maidenName = "Reyes", gender = "Female", birthDate = "1980-11-05", spouseId = "s_pedro", marriageDate = "2000-02-19"),

            p("s_tomas", "Tomas", "Cruz", "Santos", gender = "Male", birthDate = "1981-01-25", fatherId = "s_juan", motherId = "s_maria", spouseId = "s_lorna", marriageDate = "2000-12-10", birthOrder = 3),
            p("s_lorna", "Lorna", "Mendoza", "Santos", maidenName = "Luna", gender = "Female", birthDate = "1981-06-18", spouseId = "s_tomas", marriageDate = "2000-12-10"),

            // ── GEN 3 (11 members — 5 couples + 1 single across all 3 branches) ──
            // Under Roberto & Elena (2)
            p("s_miguel", "Miguel", "Cruz", "Santos", gender = "Male", birthDate = "1998-05-11", fatherId = "s_roberto", motherId = "s_elena", spouseId = "s_bea", marriageDate = "2021-04-08", birthOrder = 1),
            p("s_bea", "Bea", "Sy", "Santos", maidenName = "Tan", gender = "Female", birthDate = "1999-10-03", spouseId = "s_miguel", marriageDate = "2021-04-08"),

            // Under Pedro & Clara (3 — Ana ♥ Mark, plus single Sofia ready for lineal bloodline test!)
            p("s_ana", "Ana", "Reyes", "Santos", gender = "Female", birthDate = "2001-02-17", fatherId = "s_pedro", motherId = "s_clara", spouseId = "s_mark", marriageDate = "2023-06-12", birthOrder = 1),
            p("s_mark", "Mark", "Uy", "Lim", gender = "Male", birthDate = "2000-08-29", spouseId = "s_ana", marriageDate = "2023-06-12"),
            p("s_sofia", "Sofia", "Reyes", "Santos", gender = "Female", birthDate = "2003-04-21", fatherId = "s_pedro", motherId = "s_clara", birthOrder = 2),

            // Under Tomas & Lorna (6 — Carlo ♥ Grace, Renzo — Unmarried — Liza, Paolo ♥ Joy)
            p("s_carlo", "Carlo", "Luna", "Santos", gender = "Male", birthDate = "2001-07-09", fatherId = "s_tomas", motherId = "s_lorna", spouseId = "s_grace", marriageDate = "2023-09-02", birthOrder = 1),
            p("s_grace", "Grace", "Chua", "Santos", maidenName = "Go", gender = "Female", birthDate = "2002-03-14", spouseId = "s_carlo", marriageDate = "2023-09-02"),

            p("s_renzo", "Renzo", "Luna", "Santos", gender = "Male", birthDate = "2004-01-19", fatherId = "s_tomas", motherId = "s_lorna", maritalStatus = "Single", birthOrder = 2),
            p("s_liza", "Liza", "Ramos", "Diaz", maidenName = "Diaz", gender = "Female", birthDate = "2005-05-27", maritalStatus = "Single"),

            p("s_paolo", "Paolo", "Luna", "Santos", gender = "Male", birthDate = "2004-08-12", fatherId = "s_tomas", motherId = "s_lorna", spouseId = "s_joy", marriageDate = "2023-10-14", birthOrder = 3),
            p("s_joy", "Joy", "Ong", "Santos", maidenName = "Sy", gender = "Female", birthDate = "2005-02-06", spouseId = "s_paolo", marriageDate = "2023-10-14"),

            // ── GEN 4 (4 children) ──
            p("s_mika", "Mika", "Tan", "Santos", gender = "Female", birthDate = "2022-09-15", fatherId = "s_miguel", motherId = "s_bea", birthOrder = 1),
            p("s_kyla", "Kyla", "Diaz", "Santos", gender = "Female", birthDate = "2024-03-11", fatherId = "s_renzo", motherId = "s_liza", birthOrder = 1),
            p("s_liam", "Liam", "Diaz", "Santos", gender = "Male", birthDate = "2025-06-22", fatherId = "s_renzo", motherId = "s_liza", birthOrder = 2),
            p("s_nino", "Nino", "Sy", "Santos", gender = "Male", birthDate = "2024-11-04", fatherId = "s_paolo", motherId = "s_joy", birthOrder = 1)
        )
        assertEquals("Exact 23 members required", 23, members.size)

        // 2. Commit all 23 members to live Firestore
        val writeBatch = db.batch()
        members.forEach { m ->
            writeBatch.set(db.collection("persons").document(m.id), m)
        }
        Tasks.await(writeBatch.commit())

        // 3. Update existing Santos Family tree metadata cleanly (preserve inviteCode & owner)
        Tasks.await(
            db.collection("trees").document(treeId).update(
                mapOf(
                    "memberCount" to 23,
                    "updatedAt" to now
                )
            )
        )

        // 4. Verify live Firestore count
        val verify = Tasks.await(
            db.collection("persons")
                .whereEqualTo("treeId", treeId)
                .get()
        )
        assertEquals("Firestore Santos Family must hold exactly 23 members", 23, verify.size())

        // 5. Ensure active tree prefs point to Santos Family
        val context = ApplicationProvider.getApplicationContext<Context>()
        val treePrefs = context.getSharedPreferences("kintrace_tree_prefs", Context.MODE_PRIVATE)
        treePrefs.edit()
            .putString("active_tree_id", treeId)
            .putString("active_tree_name", "Santos Family")
            .putString("user_tree_id_$currentUid", treeId)
            .putString("user_tree_name_$currentUid", "Santos Family")
            .apply()
    }
}
