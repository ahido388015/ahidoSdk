package com.ahido.sdk.billing

import com.android.billingclient.api.Purchase
import org.junit.Assert.assertEquals
import org.junit.Test

class PurchaseProductIdsTest {
    @Test
    fun restoresLegacySingleProductPurchase() {
        val purchase = Purchase("""{"productId":"remove_ads_lifetime"}""", "")
        assertEquals(listOf("remove_ads_lifetime"), purchase.productIds)
    }

    @Test
    fun readsExistingProductIdList() {
        val purchase = Purchase("""{"productIds":["pro_monthly","extra_storage"]}""", "")
        assertEquals(listOf("pro_monthly", "extra_storage"), purchase.productIds)
    }

    @Test
    fun readsEachBilling9LineItemOnceRegardlessOfQuantity() {
        val purchase = Purchase(
            """{"products":[{"productId":"coins_100","quantity":2},{"productId":"coins_50"}]}""",
            ""
        )
        assertEquals(listOf("coins_100", "coins_50"), purchase.productIds)
    }
}
