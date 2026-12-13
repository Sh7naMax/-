package com.sh7namax.admin

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import com.sh7namax.admin.network.AdminSnapshot
import com.sh7namax.admin.network.CatalogSection
import com.sh7namax.admin.network.SiteConfig
import com.sh7namax.admin.network.WorkerApiClient
import com.sh7namax.admin.ui.MainAdminScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("sh7namax_admin_prefs", Context.MODE_PRIVATE)
        val deviceId = prefs.getString("device_id", null) ?: run {
            val generated = "APK-" + java.util.UUID.randomUUID().toString().take(8)
            prefs.edit().putString("device_id", generated).apply()
            generated
        }

        setContent {
            MaterialTheme {
                var workerUrl by remember {
                    mutableStateOf(
                        prefs.getString("worker_url", "https://yellow-mouse-aca6.alkhdry108.workers.dev/") ?: ""
                    )
                }
                var adminKey by remember {
                    mutableStateOf(prefs.getString("admin_key", "") ?: "")
                }
                var siteUrl by remember {
                    mutableStateOf(prefs.getString("site_url", "") ?: "")
                }

                var snapshot by remember { mutableStateOf(AdminSnapshot()) }
                var isLoading by remember { mutableStateOf(false) }
                var statusBanner by remember { mutableStateOf("") }

                val apiClient = remember(workerUrl, adminKey, siteUrl, deviceId) {
                    WorkerApiClient(
                        workerUrlProvider = { workerUrl },
                        adminKeyProvider = { adminKey },
                        siteUrlProvider = { siteUrl },
                        deviceIdProvider = { deviceId }
                    )
                }

                fun refreshAll() {
                    lifecycleScope.launch {
                        isLoading = true
                        val next = apiClient.fetchSnapshot()
                        snapshot = next
                        statusBanner = if (!next.ok && next.error.isNotBlank()) {
                            next.error
                        } else {
                            "تمت المزامنة"
                        }
                        isLoading = false
                    }
                }

                LaunchedEffect(apiClient) {
                    refreshAll()
                    while (true) {
                        delay(8000L)
                        apiClient.sendHeartbeat()
                        val next = apiClient.fetchSnapshot()
                        if (next.ok) snapshot = next
                    }
                }

                MainAdminScreen(
                    workerUrl = workerUrl,
                    onWorkerUrlChange = {
                        workerUrl = it
                        prefs.edit().putString("worker_url", it).apply()
                    },
                    adminKey = adminKey,
                    onAdminKeyChange = {
                        adminKey = it
                        prefs.edit().putString("admin_key", it).apply()
                    },
                    siteUrl = siteUrl,
                    onSiteUrlChange = {
                        siteUrl = it
                        prefs.edit().putString("site_url", it).apply()
                    },
                    snapshot = snapshot,
                    isLoading = isLoading,
                    statusBanner = statusBanner,
                    onRefresh = { refreshAll() },
                    onOrderSetAmount = { reqId, amt ->
                        lifecycleScope.launch {
                            val (_, msg) = apiClient.orderSetAmount(reqId, amt)
                            statusBanner = msg
                            refreshAll()
                        }
                    },
                    onOrderConfirm = { reqId ->
                        lifecycleScope.launch {
                            val (_, msg) = apiClient.orderConfirm(reqId)
                            statusBanner = msg
                            refreshAll()
                        }
                    },
                    onOrderReject = { reqId, reason ->
                        lifecycleScope.launch {
                            val (_, msg) = apiClient.orderReject(reqId, reason)
                            statusBanner = msg
                            refreshAll()
                        }
                    },
                    onResolveOrder = { reqId, decision, replyText, amt ->
                        lifecycleScope.launch {
                            val (_, msg) = apiClient.resolveOrder(reqId, decision, replyText, amt)
                            statusBanner = msg
                            refreshAll()
                        }
                    },
                    onAdjustBalance = { userId, mode, amt, note ->
                        lifecycleScope.launch {
                            val (_, msg) = apiClient.adjustBalance(userId, mode, amt, note)
                            statusBanner = msg
                            refreshAll()
                        }
                    },
                    onTransferCashback = { userId, amt, all, note ->
                        lifecycleScope.launch {
                            val (_, msg) = apiClient.transferCashback(userId, amt, all, note)
                            statusBanner = msg
                            refreshAll()
                        }
                    },
                    onAdjustCashback = { userId, mode, amt, note ->
                        lifecycleScope.launch {
                            val (_, msg) = apiClient.adjustCashback(userId, mode, amt, note)
                            statusBanner = msg
                            refreshAll()
                        }
                    },
                    onCreateAccount = { username, password, bal ->
                        lifecycleScope.launch {
                            val (ok, msg) = apiClient.createAccount(username, password, bal)
                            statusBanner = msg
                            if (ok) refreshAll()
                        }
                    },
                    onSaveCatalog = { sections: List<CatalogSection> ->
                        lifecycleScope.launch {
                            val (_, msg) = apiClient.saveCatalog(sections)
                            statusBanner = msg
                            refreshAll()
                        }
                    },
                    onSaveConfig = { cfg: SiteConfig ->
                        lifecycleScope.launch {
                            val ok = apiClient.updateConfig(cfg)
                            statusBanner = if (ok) "تم حفظ المتغيرات والنسب" else "فشل حفظ المتغيرات"
                            refreshAll()
                        }
                    },
                    onBindSiteKeys = { targetSite, label, key, role, perms ->
                        lifecycleScope.launch {
                            val res = apiClient.saveSiteBinding(targetSite, label, key, role, perms)
                            statusBanner = if (res?.optBoolean("ok", false) == true) "تم حفظ مفتاح الربط" else "فشل حفظ المفتاح"
                            refreshAll()
                        }
                    },
                    onSaveWallets = { wallets ->
                        lifecycleScope.launch {
                            val ok = apiClient.updateWallets(wallets)
                            statusBanner = if (ok) "تم حفظ المحافظ" else "فشل حفظ المحافظ"
                            refreshAll()
                        }
                    }
                )
            }
        }
    }
}
