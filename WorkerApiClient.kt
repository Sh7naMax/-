package com.sh7namax.admin.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class WorkerApiClient(
    private val workerUrlProvider: () -> String,
    private val adminKeyProvider: () -> String,
    private val siteUrlProvider: () -> String,
    private val deviceIdProvider: () -> String
) {
    private fun normalizedEndpoint(): String {
        val raw = workerUrlProvider().trim()
        return if (raw.endsWith("/")) raw.dropLast(1) else raw
    }

    private suspend fun getJson(queryString: String): JSONObject? = withContext(Dispatchers.IO) {
        val base = normalizedEndpoint()
        if (base.isBlank()) return@withContext null
        val sep = if (base.contains("?")) "&" else "?"
        val url = URL("$base$sep$queryString")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
            val key = adminKeyProvider().trim()
            if (key.isNotEmpty()) setRequestProperty("X-Admin-Key", key)
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            JSONObject(text)
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun postJson(payload: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        val base = normalizedEndpoint()
        if (base.isBlank()) return@withContext null
        val key = adminKeyProvider().trim()
        val url = URL(base)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 10000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            if (key.isNotEmpty()) setRequestProperty("X-Admin-Key", key)
            setRequestProperty("X-Role", "apk")
            setRequestProperty("X-Device-Id", deviceIdProvider())
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            JSONObject(text)
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun sendHeartbeat(): TripleLinkStatus? {
        val res = postJson(JSONObject().apply { put("action", "admin_check") }) ?: return null
        if (!res.optBoolean("admin", false)) return null
        val now = System.currentTimeMillis()
        return TripleLinkStatus(
            allConnected = false,
            worker = TripleLinkEndpoint(online = true, lastSeen = now, deviceId = "cloudflare-worker"),
            apk = TripleLinkEndpoint(online = true, lastSeen = now, deviceId = deviceIdProvider())
        )
    }

    suspend fun fetchCatalog(): List<CatalogSection> {
        val raw = getJson("action=catalog_get") ?: return emptyList()
        val cat = raw.optJSONObject("catalog") ?: return emptyList()
        return parseCatalog(cat.optJSONArray("sections"))
    }

    suspend fun saveCatalog(sections: List<CatalogSection>): Pair<Boolean, String> {
        val secArr = JSONArray()
        sections.forEach { sec ->
            val itemsArr = JSONArray()
            sec.items.forEach { item ->
                val itemObj = JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    if (item.price == null) put("price", JSONObject.NULL) else put("price", item.price)
                    put("feeKind", item.feeKind)
                    put("active", item.active)
                }
                if (item.packages.isNotEmpty()) {
                    val pkgArr = JSONArray()
                    item.packages.forEach { pkg ->
                        pkgArr.put(JSONObject().apply {
                            put("id", pkg.id)
                            put("name", pkg.name)
                            put("price", pkg.price)
                        })
                    }
                    itemObj.put("packages", pkgArr)
                }
                itemsArr.put(itemObj)
            }
            secArr.put(JSONObject().apply {
                put("id", sec.id)
                put("title", sec.title)
                put("flow", sec.flow)
                put("items", itemsArr)
            })
        }
        val body = JSONObject().apply {
            put("action", "catalog_set")
            put("catalog", JSONObject().apply { put("sections", secArr) })
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            true to "تم حفظ الكتالوج بنجاح"
        } else {
            false to res.optString("error", "فشل حفظ الكتالوج")
        }
    }

    suspend fun fetchSnapshot(): AdminSnapshot {
        val dev = java.net.URLEncoder.encode(deviceIdProvider(), "UTF-8")
        val site = java.net.URLEncoder.encode(siteUrlProvider(), "UTF-8")
        val raw = getJson("ping=1&deviceId=$dev&siteUrl=$site")
            ?: return AdminSnapshot(ok = false, error = "تعذر الاتصال بالـ Worker")

        if (!raw.has("customers") || !raw.has("orders")) {
            return AdminSnapshot(ok = false, error = "المفتاح غير صحيح أو غير مضبوط على الـ Worker")
        }

        val cfg = parseSiteConfig(raw.optJSONObject("config"))
        val allOrders = parseOrders(raw.optJSONArray("orders"))
        val queue = allOrders.filter { it.isActiveQueue }
        val ledger = allOrders.filter { !it.isActiveQueue }
        val accounts = parseAccounts(raw.optJSONArray("customers"))
        val catalog = fetchCatalog()

        val client = raw.optJSONObject("client")
        val clientOnline = client?.optBoolean("online", false) ?: false
        val now = System.currentTimeMillis()
        val link = TripleLinkStatus(
            allConnected = clientOnline,
            client = TripleLinkEndpoint(
                online = clientOnline,
                lastSeen = client?.optLong("lastSeen", 0L) ?: 0L,
                siteUrl = client?.optString("siteUrl", "") ?: "",
                deviceId = client?.optString("deviceId", "") ?: ""
            ),
            worker = TripleLinkEndpoint(online = true, lastSeen = now, deviceId = "cloudflare-worker"),
            apk = TripleLinkEndpoint(online = true, lastSeen = now, deviceId = deviceIdProvider())
        )

        return AdminSnapshot(
            ok = true,
            config = cfg,
            accounts = accounts,
            ledger = ledger,
            queue = queue,
            catalog = catalog,
            link = link,
            bindings = parseBindings(raw.optJSONArray("bindings")),
            wallets = parseWallets(raw.optJSONObject("wallets"))
        )
    }

    suspend fun updateConfig(config: SiteConfig): Boolean {
        val body = JSONObject().apply {
            put("action", "update_config")
            put("config", JSONObject().apply {
                put("siteName", config.siteName)
                put("supportPhone", config.supportPhone)
                put("supportWhatsApp", config.supportWhatsApp)
                put("requireStrictTripleLink", config.requireStrictTripleLink)
                put("rates", JSONObject().apply {
                    put("depositFeeRate", config.depositFeeRate)
                    put("carrierTopupFeeRate", config.carrierTopupFeeRate)
                    put("orderShippingFeeRate", config.orderShippingFeeRate)
                    put("cashbackRate", config.cashbackRate)
                    put("minDepositAmount", config.minDeposit)
                    put("maxDepositAmount", config.maxDeposit)
                })
            })
        }
        val res = postJson(body) ?: return false
        return res.optBoolean("ok", false)
    }

    /** تحديد المبلغ لطلب فحص (two_step) -> يتحول ready ويبدأ عداد الـ 15 دقيقة */
    suspend fun orderSetAmount(reqId: String, amount: Double): Pair<Boolean, String> {
        val body = JSONObject().apply {
            put("action", "order_set_amount")
            put("reqId", reqId)
            put("amount", amount)
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            true to "تم تحديد المبلغ ($amount) للطلب $reqId"
        } else {
            false to res.optString("error", "تعذر تحديد المبلغ")
        }
    }

    /** تأكيد طلب خدمة جديد (order_confirm) بعد ما يكون العميل دفع وبقى awaiting_admin */
    suspend fun orderConfirm(reqId: String): Pair<Boolean, String> {
        val body = JSONObject().apply {
            put("action", "order_confirm")
            put("reqId", reqId)
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            true to "تم تأكيد الشحن للطلب $reqId"
        } else {
            false to res.optString("error", "تعذر تأكيد الطلب")
        }
    }

    /** رفض طلب خدمة جديد (order_reject) */
    suspend fun orderReject(reqId: String, replyText: String = "أعد المحاولة في وقت لاحق"): Pair<Boolean, String> {
        val body = JSONObject().apply {
            put("action", "order_reject")
            put("reqId", reqId)
            if (replyText.isNotBlank()) put("replyText", replyText)
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            true to "تم رفض الطلب $reqId"
        } else {
            false to res.optString("error", "تعذر رفض الطلب")
        }
    }

    /** قرار على طلب إيداع أو طلب قديم (confirm_order / reject_order) */
    suspend fun resolveOrder(
        reqId: String,
        decision: String,
        replyText: String? = null,
        amount: Double? = null
    ): Pair<Boolean, String> {
        val action = if (decision == "rejected") "reject_order" else "confirm_order"
        val body = JSONObject().apply {
            put("action", action)
            put("reqId", reqId)
            if (!replyText.isNullOrBlank()) put("replyText", replyText)
            if (action == "confirm_order" && amount != null && amount > 0.0) {
                put("amount", amount)
                put("net", amount)
                put("total", amount)
            }
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            true to "تم تنفيذ القرار على الطلب $reqId"
        } else {
            false to res.optString("error", "فشل تنفيذ القرار")
        }
    }

    /** إضافة أو خصم من رصيد عميل */
    suspend fun adjustBalance(userId: String, mode: String, amount: Double, note: String = ""): Pair<Boolean, String> {
        val delta = if (mode == "deduct") -amount else amount
        val body = JSONObject().apply {
            put("action", "adjust_balance")
            put("userId", userId)
            put("delta", delta)
            put("note", note)
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            true to "تم تحديث رصيد $userId"
        } else {
            false to res.optString("error", "فشل تحديث الرصيد")
        }
    }

    /** نقل الكاش باك إلى الرصيد الأساسي (cashback_transfer) */
    suspend fun transferCashback(userId: String, amount: Double?, transferAll: Boolean, note: String = ""): Pair<Boolean, String> {
        val body = JSONObject().apply {
            put("action", "cashback_transfer")
            put("userId", userId)
            if (transferAll) {
                put("all", true)
            } else if (amount != null) {
                put("amount", amount)
            }
            if (note.isNotBlank()) put("note", note)
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            true to "تم نقل الكاش باك إلى الرصيد للعميل $userId"
        } else {
            false to res.optString("error", "فشل نقل الكاش باك")
        }
    }

    /** تعديل الكاش باك (add / deduct / set) */
    suspend fun adjustCashback(userId: String, mode: String, amount: Double, note: String = ""): Pair<Boolean, String> {
        val body = JSONObject().apply {
            put("action", "cashback_adjust")
            put("userId", userId)
            put("mode", mode)
            put("amount", amount)
            if (note.isNotBlank()) put("note", note)
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            true to "تم تعديل الكاش باك للعميل $userId"
        } else {
            false to res.optString("error", "فشل تعديل الكاش باك")
        }
    }

    suspend fun createAccount(username: String, password: String, initialBalance: Double = 0.0): Pair<Boolean, String> {
        val body = JSONObject().apply {
            put("action", "register")
            put("username", username)
            put("password", password)
            put("balance", initialBalance)
        }
        val res = postJson(body) ?: return false to "تعذر الاتصال بالـ Worker"
        return if (res.optBoolean("ok", false)) {
            val acc = res.optJSONObject("account")
            true to "تم إنشاء الحساب (${acc?.optString("userId") ?: ""})"
        } else {
            false to res.optString("error", "تعذر إنشاء الحساب")
        }
    }

    suspend fun updateWallets(wallets: Map<String, String>): Boolean {
        val body = JSONObject().apply {
            put("action", "update_wallets")
            put("wallets", JSONObject().apply {
                wallets.forEach { (k, v) -> put(k, v.trim()) }
            })
        }
        val res = postJson(body) ?: return false
        return res.optBoolean("ok", false)
    }

    suspend fun saveSiteBinding(siteUrl: String, label: String, adminKey: String, staffRole: String, permissions: List<String>): JSONObject? {
        val body = JSONObject().apply {
            put("action", "bind_site_keys")
            put("siteUrl", siteUrl)
            put("label", label)
            put("newKey", adminKey)
            put("staffRole", staffRole)
            put("permissions", JSONArray(permissions))
        }
        return postJson(body)
    }

    private fun parseCatalog(arr: JSONArray?): List<CatalogSection> {
        if (arr == null) return emptyList()
        val list = mutableListOf<CatalogSection>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val itemsArr = s.optJSONArray("items")
            val items = mutableListOf<CatalogItem>()
            if (itemsArr != null) {
                for (j in 0 until itemsArr.length()) {
                    val itObj = itemsArr.optJSONObject(j) ?: continue
                    val priceVal = if (itObj.isNull("price")) null else itObj.optDouble("price", 0.0)
                    val pkgsArr = itObj.optJSONArray("packages")
                    val pkgs = mutableListOf<CatalogPackage>()
                    if (pkgsArr != null) {
                        for (k in 0 until pkgsArr.length()) {
                            val pObj = pkgsArr.optJSONObject(k) ?: continue
                            pkgs.add(
                                CatalogPackage(
                                    id = pObj.optString("id", ""),
                                    name = pObj.optString("name", ""),
                                    price = pObj.optDouble("price", 0.0)
                                )
                            )
                        }
                    }
                    items.add(
                        CatalogItem(
                            id = itObj.optString("id", ""),
                            name = itObj.optString("name", ""),
                            price = priceVal,
                            feeKind = itObj.optString("feeKind", "product"),
                            active = itObj.optBoolean("active", true),
                            packages = pkgs
                        )
                    )
                }
            }
            list.add(
                CatalogSection(
                    id = s.optString("id", ""),
                    title = s.optString("title", ""),
                    flow = s.optString("flow", "two_step"),
                    items = items
                )
            )
        }
        return list
    }

    private fun parseWallets(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val map = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = obj.optString(k, "")
        }
        return map
    }

    private fun parseBindings(arr: JSONArray?): Map<String, SiteBindingInfo> {
        if (arr == null) return emptyMap()
        val map = mutableMapOf<String, SiteBindingInfo>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val perms = mutableListOf<String>()
            val pa = o.optJSONArray("permissions")
            if (pa != null) for (j in 0 until pa.length()) perms.add(pa.optString(j))
            if (perms.isEmpty()) perms.add("all")
            val url = o.optString("siteUrl", "")
            map[url] = SiteBindingInfo(
                siteUrl = url,
                label = o.optString("label", url),
                role = o.optString("role", "operator"),
                permissions = perms,
                adminKey = if (o.optBoolean("hasKey", false)) "••••" else "",
                updatedAt = 0L
            )
        }
        return map
    }

    private fun parseSiteConfig(obj: JSONObject?): SiteConfig {
        if (obj == null) return SiteConfig()
        val rates = obj.optJSONObject("rates") ?: JSONObject()
        return SiteConfig(
            siteName = obj.optString("siteName", "شحنة ماكس"),
            supportPhone = obj.optString("supportPhone", "01016951659"),
            supportWhatsApp = obj.optString("supportWhatsApp", "201016951659"),
            depositFeeRate = rates.optDouble("depositFeeRate", 0.02),
            carrierTopupFeeRate = rates.optDouble("carrierTopupFeeRate", 0.15),
            orderShippingFeeRate = rates.optDouble("orderShippingFeeRate", 0.01),
            cashbackRate = rates.optDouble("cashbackRate", 0.0025),
            minDeposit = rates.optDouble("minDepositAmount", 5.0),
            maxDeposit = rates.optDouble("maxDepositAmount", 10000.0),
            workerControlledCarrierBalance = true,
            requireStrictTripleLink = obj.optBoolean("requireStrictTripleLink", false)
        )
    }

    private fun parseAccounts(arr: JSONArray?): List<CustomerAccount> {
        if (arr == null) return emptyList()
        val list = mutableListOf<CustomerAccount>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                CustomerAccount(
                    userId = o.optString("userId", ""),
                    username = o.optString("username", ""),
                    displayName = o.optString("displayName", o.optString("username", "")),
                    balance = o.optDouble("balance", 0.0),
                    cashback = o.optDouble("cashback", 0.0),
                    createdAt = 0L
                )
            )
        }
        return list
    }

    private fun flattenDetails(obj: JSONObject?, prefix: String = "", out: MutableMap<String, String> = mutableMapOf()): Map<String, String> {
        if (obj == null) return out
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val label = if (prefix.isEmpty()) k else "$prefix.$k"
            val v = obj.opt(k)
            when (v) {
                null -> {}
                is JSONObject -> flattenDetails(v, label, out)
                else -> if (v.toString().isNotBlank() && v != JSONObject.NULL) out[label] = v.toString()
            }
        }
        return out
    }

    private fun parseOrders(arr: JSONArray?): List<AdminOrderItem> {
        if (arr == null) return emptyList()
        val list = mutableListOf<AdminOrderItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val meta = o.optJSONObject("meta") ?: JSONObject()
            val details = flattenDetails(meta)
            list.add(
                AdminOrderItem(
                    reqId = o.optString("reqId", ""),
                    action = o.optString("action", ""),
                    type = o.optString("type", ""),
                    flow = o.optString("flow", ""),
                    userId = o.optString("userId", ""),
                    username = o.optString("username", ""),
                    wallet = o.optString("wallet", ""),
                    method = o.optString("method", ""),
                    carrier = meta.optString("carrier", ""),
                    phone = meta.optString("phone", ""),
                    number = meta.optString("number", ""),
                    productName = o.optString("productName", meta.optString("productName", "")),
                    feeKind = o.optString("feeKind", ""),
                    amount = if (o.isNull("amount")) 0.0 else o.optDouble("amount", 0.0),
                    fee = if (o.isNull("fee")) 0.0 else o.optDouble("fee", 0.0),
                    total = if (o.isNull("total")) 0.0 else o.optDouble("total", 0.0),
                    net = if (o.isNull("net")) 0.0 else o.optDouble("net", 0.0),
                    paid = if (o.isNull("paid")) 0.0 else o.optDouble("paid", 0.0),
                    status = o.optString("status", "pending"),
                    replyText = o.optString("replyText", ""),
                    time = o.optString("createdAt", ""),
                    readyAt = o.optString("readyAt", ""),
                    details = details
                )
            )
        }
        return list
    }
}
