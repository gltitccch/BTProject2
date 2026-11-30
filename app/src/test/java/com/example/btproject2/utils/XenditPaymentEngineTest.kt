package com.example.btproject2.utils

import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.ConflictChoice
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.SyncConflictEvent
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XenditPaymentEngineTest {

    @Test
    fun invoiceStatusFlags_classifyPaidSettledPendingExpiredFailedAccurately() {
        val paid = XenditPaymentEngine.XenditInvoice(status = "PAID")
        assertTrue(paid.isPaid)
        assertFalse(paid.isPending)
        assertFalse(paid.isExpired)
        assertFalse(paid.isFailed)

        val settled = XenditPaymentEngine.XenditInvoice(status = "settled")
        assertTrue(settled.isPaid)
        assertFalse(settled.isPending)

        val pending = XenditPaymentEngine.XenditInvoice(status = "PENDING")
        assertTrue(pending.isPending)
        assertFalse(pending.isPaid)
        assertFalse(pending.isExpired)
        assertFalse(pending.isFailed)

        val expired = XenditPaymentEngine.XenditInvoice(status = "EXPIRED")
        assertTrue(expired.isExpired)
        assertFalse(expired.isPaid)
        assertFalse(expired.isPending)

        val failed = XenditPaymentEngine.XenditInvoice(status = "FAILED")
        assertTrue(failed.isFailed)
        assertFalse(failed.isPaid)
        assertFalse(failed.isPending)

        val voided = XenditPaymentEngine.XenditInvoice(status = "VOIDED")
        assertTrue(voided.isFailed)
        assertFalse(voided.isPending)
    }

    @Test
    fun isSandboxKey_distinguishesDevelopmentAndProductionKeys() {
        assertTrue(XenditPaymentEngine.isSandboxKey("xnd_development_abc123"))
        assertTrue(XenditPaymentEngine.isSandboxKey("XND_DEVELOPMENT_XYZ"))
        assertTrue(XenditPaymentEngine.isSandboxKey(""))
        assertFalse(XenditPaymentEngine.isSandboxKey("xnd_production_live987654"))
    }

    @Test
    fun buildExternalId_formatsPrefixAndSanitizesTreeId() {
        val passRef = XenditPaymentEngine.buildExternalId(
            productType = XenditPaymentEngine.ProductType.HERITAGE_PASS,
            treeId = "tree_8f3a-19b2-extra",
            timestampMs = 1764500000000L
        )
        assertEquals("KT-PASS-tree8f3a-1764500000000", passRef)

        val boosterRef = XenditPaymentEngine.buildExternalId(
            productType = XenditPaymentEngine.ProductType.CLAN_BOOSTER,
            treeId = "russell_family",
            timestampMs = 1764500000001L
        )
        assertEquals("KT-BOOST-russellf-1764500000001", boosterRef)
    }

    @Test
    fun computeUpgradedQuotas_matchesTier1AndTier2Rules() {
        val (tier1Members, tier1Moments) = XenditPaymentEngine.computeUpgradedQuotas(
            currentMemberQuota = 50,
            currentMomentQuota = 15,
            productType = XenditPaymentEngine.ProductType.HERITAGE_PASS
        )
        assertEquals(200, tier1Members)
        assertEquals(300, tier1Moments)

        val (tier2Members, tier2Moments) = XenditPaymentEngine.computeUpgradedQuotas(
            currentMemberQuota = 200,
            currentMomentQuota = 300,
            productType = XenditPaymentEngine.ProductType.CLAN_BOOSTER
        )
        assertEquals(350, tier2Members)
        assertEquals(600, tier2Moments)
    }

    @Test
    fun notifyTreeQuotaUpgraded_broadcastsToSubscribedScreens() {
        val sync = CentralTreeSynchronizer.getInstance()
        val received = mutableListOf<TreeSyncEvent>()

        val listener = object : SyncEventListener {
            override val subscriberKey: String = "test_quota_listener"
            override val screenType: AffectedScreen = AffectedScreen.FAMILY_MOMENTS
            override val interestedTreeId: String = "tree_quota_test"

            override fun onSyncEvent(event: TreeSyncEvent) {
                received.add(event)
            }

            override fun onConflictDetected(
                conflict: SyncConflictEvent,
                resolver: (ConflictChoice) -> Unit
            ) {
                resolver(ConflictChoice.REFRESH)
            }
        }

        try {
            sync.registerListener(listener)
            sync.notifyTreeQuotaUpgraded(
                treeId = "tree_quota_test",
                newMemberQuota = 200,
                newMomentQuota = 300,
                isPremium = true,
                sourceScreen = "UnitTest"
            )
            assertEquals(1, received.size)
            assertEquals(SyncChangeType.TREE_QUOTA_UPGRADED, received.first().changeType)
            assertEquals("tree_quota_test", received.first().treeId)
        } finally {
            sync.unregisterListener(listener)
        }
    }
}
