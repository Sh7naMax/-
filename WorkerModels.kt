package com.sh7namax.admin.network

data class TripleLinkEndpoint(
    val online: Boolean = false,
    val lastSeen: Long = 0L,
    val siteUrl: String = "",
    val deviceId: String = ""
)

data class TripleLinkStatus(
    val allConnected: Boolean = false,
    val client: TripleLinkEndpoint = TripleLinkEndpoint(),
    val worker: TripleLinkEndpoint = TripleLinkEndpoint(online = true),
    val apk: TripleLinkEndpoint = TripleLinkEndpoint()
)

data class SitePackages(
    val flex: List<Map<String, Any>> = emptyList(),
    val games: List<Map<String, Any>> = emptyList(),
    val programs: List<Map<String, Any>> = emptyList()
)

data class SiteConfig(
    val siteName: String = "شحنة ماكس",
    val supportPhone: String = "01016951659",
    val supportWhatsApp: String = "201016951659",
    val depositFeeRate: Double = 0.02,
    val carrierTopupFeeRate: Double = 0.15,
    val orderShippingFeeRate: Double = 0.01,
    val cashbackRate: Double = 0.0025,
    val minDeposit: Double = 5.0,
    val maxDeposit: Double = 10000.0,
    val workerControlledCarrierBalance: Boolean = true,
    val requireStrictTripleLink: Boolean = false
)

data class CustomerAccount(
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val balance: Double = 0.0,
    val cashback: Double = 0.0,
    val createdAt: Long = 0L
)

data class AdminOrderItem(
    val reqId: String = "",
    val action: String = "",
    val type: String = "",
    val flow: String = "",
    val userId: String = "",
    val username: String = "",
    val wallet: String = "",
    val method: String = "",
    val carrier: String = "",
    val phone: String = "",
    val number: String = "",
    val productName: String = "",
    val feeKind: String = "",
    val amount: Double = 0.0,
    val fee: Double = 0.0,
    val total: Double = 0.0,
    val net: Double = 0.0,
    val paid: Double = 0.0,
    val status: String = "pending",
    val replyText: String = "",
    val time: String = "",
    val readyAt: String = "",
    val details: Map<String, String> = emptyMap()
) {
    val isActiveQueue: Boolean
        get() = status in setOf("pending", "checking", "ready", "awaiting_admin")
}

data class CatalogPackage(
    val id: String = "",
    val name: String = "",
    val price: Double = 0.0
)

data class CatalogItem(
    val id: String = "",
    val name: String = "",
    val price: Double? = null,
    val feeKind: String = "product",
    val active: Boolean = true,
    val packages: List<CatalogPackage> = emptyList()
)

data class CatalogSection(
    val id: String = "",
    val title: String = "",
    val flow: String = "two_step",
    val items: List<CatalogItem> = emptyList()
)

data class SiteBindingInfo(
    val siteUrl: String = "",
    val label: String = "",
    val role: String = "operator",
    val permissions: List<String> = listOf("all"),
    val adminKey: String = "",
    val updatedAt: Long = 0L
)

data class AdminSnapshot(
    val ok: Boolean = false,
    val config: SiteConfig = SiteConfig(),
    val accounts: List<CustomerAccount> = emptyList(),
    val ledger: List<AdminOrderItem> = emptyList(),
    val queue: List<AdminOrderItem> = emptyList(),
    val catalog: List<CatalogSection> = emptyList(),
    val link: TripleLinkStatus = TripleLinkStatus(),
    val bindings: Map<String, SiteBindingInfo> = emptyMap(),
    val error: String = "",
    val wallets: Map<String, String> = emptyMap()
)
