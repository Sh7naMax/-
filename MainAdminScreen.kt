package com.sh7namax.admin.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sh7namax.admin.network.*
import java.io.BufferedReader
import java.io.InputStreamReader

private fun statusArabicLabel(status: String): String = when (status) {
    "checking" -> "جاري التحقق (حدد المبلغ)"
    "ready" -> "المبلغ جاهز (بانتظار دفع العميل)"
    "awaiting_admin" -> "بانتظار التأكيد (تم الدفع من رصيد العميل)"
    "pending" -> "معلق / بانتظار المراجعة"
    "confirmed" -> "مؤكد"
    "rejected" -> "مرفوض"
    "expired" -> "منتهي المهلة"
    else -> status
}

@Composable
fun MainAdminScreen(
    workerUrl: String,
    onWorkerUrlChange: (String) -> Unit,
    adminKey: String,
    onAdminKeyChange: (String) -> Unit,
    siteUrl: String,
    onSiteUrlChange: (String) -> Unit,
    snapshot: AdminSnapshot,
    isLoading: Boolean,
    statusBanner: String,
    onRefresh: () -> Unit,
    onOrderSetAmount: (reqId: String, amount: Double) -> Unit,
    onOrderConfirm: (reqId: String) -> Unit,
    onOrderReject: (reqId: String, reason: String) -> Unit,
    onResolveOrder: (reqId: String, decision: String, replyText: String?, amount: Double?) -> Unit,
    onAdjustBalance: (userId: String, mode: String, amount: Double, note: String) -> Unit,
    onTransferCashback: (userId: String, amount: Double?, transferAll: Boolean, note: String) -> Unit,
    onAdjustCashback: (userId: String, mode: String, amount: Double, note: String) -> Unit,
    onCreateAccount: (username: String, password: String, balance: Double) -> Unit,
    onSaveCatalog: (List<CatalogSection>) -> Unit,
    onSaveConfig: (SiteConfig) -> Unit,
    onBindSiteKeys: (targetSiteUrl: String, label: String, key: String, role: String, permissions: List<String>) -> Unit,
    onSaveWallets: (Map<String, String>) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "الطلبات (${snapshot.queue.size})",
        "العملاء والكاش باك",
        "الكتالوج",
        "المتغيرات",
        "السجلات",
        "ملفات",
        "الاتصال والمفاتيح",
        "المحافظ"
    )

    val canExecute = snapshot.link.allConnected || !snapshot.config.requireStrictTripleLink
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "لوحة تحكم شحنة ماكس (APK)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Button(onClick = onRefresh, enabled = !isLoading) {
                Text(if (isLoading) "..." else "تحديث")
            }
        }

        if (!snapshot.link.allConnected) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    text = "تنبيه الاتصال الثلاثي: الموقع=${if (snapshot.link.client.online) "متصل" else "منقطع"} | الوركر=${if (snapshot.link.worker.online) "متصل" else "منقطع"} | APK=${if (snapshot.link.apk.online) "متصل" else "منقطع"}",
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (statusBanner.isNotBlank()) {
            Text(text = statusBanner, style = MaterialTheme.typography.bodySmall)
        }

        ScrollableTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(title) }
                )
            }
        }

        when (selectedTab) {
            0 -> OrdersNotificationTab(
                orders = snapshot.queue,
                canExecute = canExecute,
                onOrderSetAmount = onOrderSetAmount,
                onOrderConfirm = onOrderConfirm,
                onOrderReject = onOrderReject,
                onResolveOrder = onResolveOrder
            )
            1 -> CustomersAccountsTab(
                accounts = snapshot.accounts,
                canExecute = canExecute,
                onAdjustBalance = onAdjustBalance,
                onTransferCashback = onTransferCashback,
                onAdjustCashback = onAdjustCashback,
                onCreateAccount = onCreateAccount,
                onExport = { shareExport(context, snapshot) }
            )
            2 -> CatalogEditorTab(
                initialSections = snapshot.catalog,
                canExecute = canExecute,
                onSaveCatalog = onSaveCatalog
            )
            3 -> ConfigVariablesTab(
                initialConfig = snapshot.config,
                canExecute = canExecute,
                onSaveConfig = onSaveConfig
            )
            4 -> LedgerHistoryTab(entries = snapshot.ledger)
            5 -> TxtFilesViewerTab()
            6 -> TripleLinkAndKeysTab(
                workerUrl = workerUrl,
                onWorkerUrlChange = onWorkerUrlChange,
                adminKey = adminKey,
                onAdminKeyChange = onAdminKeyChange,
                siteUrl = siteUrl,
                onSiteUrlChange = onSiteUrlChange,
                link = snapshot.link,
                bindings = snapshot.bindings,
                onBindSiteKeys = onBindSiteKeys
            )
            7 -> WalletsTab(
                wallets = snapshot.wallets,
                canExecute = canExecute,
                onSaveWallets = onSaveWallets
            )
        }
    }
}

@Composable
private fun OrdersNotificationTab(
    orders: List<AdminOrderItem>,
    canExecute: Boolean,
    onOrderSetAmount: (String, Double) -> Unit,
    onOrderConfirm: (String) -> Unit,
    onOrderReject: (String, String) -> Unit,
    onResolveOrder: (String, String, String?, Double?) -> Unit
) {
    val perOrderAmounts = remember { mutableStateMapOf<String, String>() }
    val perOrderRejectReason = remember { mutableStateMapOf<String, String>() }

    if (orders.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("لا توجد طلبات نشطة حالياً")
        }
        return
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(orders, key = { it.reqId.ifBlank { it.hashCode().toString() } }) { ord ->
            val isNewOrderFlow = ord.action == "order_create" ||
                ord.status in setOf("checking", "ready", "awaiting_admin")

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("طلب: ${ord.reqId}", fontWeight = FontWeight.Bold)
                    Text("الحالة: ${statusArabicLabel(ord.status)}", fontWeight = FontWeight.Bold)
                    if (ord.productName.isNotBlank()) {
                        Text("الخدمة: ${ord.productName}")
                    }
                    Text("المستخدم: ${ord.username} (${ord.userId})")
                    if (ord.time.isNotBlank()) {
                        Text("الوقت: ${ord.time}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (ord.details.isNotEmpty()) {
                        Text("تفاصيل الطلب:", fontWeight = FontWeight.Bold)
                        ord.details.forEach { (k, v) ->
                            Text("$k: $v", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (ord.amount > 0 || ord.total > 0 || ord.net > 0) {
                        Text(
                            "المبلغ: ${ord.amount} | الرسوم: ${ord.fee} | الإجمالي: ${if (ord.total > 0) ord.total else ord.net}"
                        )
                    }
                    if (ord.wallet.isNotBlank() || ord.phone.isNotBlank() || ord.number.isNotBlank()) {
                        Text("البيانات: ${ord.wallet} ${ord.phone} ${ord.number}".trim())
                    }

                    if (isNewOrderFlow) {
                        if (ord.status in setOf("checking", "ready", "expired")) {
                            val amtText = perOrderAmounts[ord.reqId] ?: (if (ord.amount > 0) ord.amount.toString() else "")
                            OutlinedTextField(
                                value = amtText,
                                onValueChange = { perOrderAmounts[ord.reqId] = it },
                                label = { Text("اكتب مبلغ الفاتورة / الباقة") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = canExecute && (amtText.toDoubleOrNull() ?: 0.0) > 0.0,
                                onClick = {
                                    val v = amtText.toDoubleOrNull() ?: 0.0
                                    if (v > 0.0) onOrderSetAmount(ord.reqId, v)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("حدد المبلغ")
                            }
                        }

                        if (ord.status == "awaiting_admin") {
                            Button(
                                enabled = canExecute,
                                onClick = { onOrderConfirm(ord.reqId) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("تأكيد (دفعت للعميل)")
                            }
                        }

                        val reasonText = perOrderRejectReason[ord.reqId] ?: ""
                        OutlinedTextField(
                            value = reasonText,
                            onValueChange = { perOrderRejectReason[ord.reqId] = it },
                            label = { Text("سبب الرفض (اختياري)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            enabled = canExecute && ord.status != "confirmed",
                            onClick = {
                                onOrderReject(
                                    ord.reqId,
                                    reasonText.trim().ifBlank { "أعد المحاولة في وقت لاحق" }
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("رفض")
                        }
                    } else {
                        val legacyAmt = perOrderAmounts[ord.reqId] ?: ""
                        OutlinedTextField(
                            value = legacyAmt,
                            onValueChange = { perOrderAmounts[ord.reqId] = it },
                            label = { Text("تعديل المبلغ قبل التأكيد (اختياري)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = canExecute && ord.status != "confirmed",
                                onClick = {
                                    val amt = legacyAmt.toDoubleOrNull()
                                    onResolveOrder(ord.reqId, "confirmed", "تم التأكيد", amt)
                                }
                            ) {
                                Text("قبول / تأكيد")
                            }
                            OutlinedButton(
                                enabled = canExecute && ord.status != "rejected",
                                onClick = {
                                    onResolveOrder(ord.reqId, "rejected", "مرفوض", null)
                                }
                            ) {
                                Text("رفض")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomersAccountsTab(
    accounts: List<CustomerAccount>,
    canExecute: Boolean,
    onAdjustBalance: (String, String, Double, String) -> Unit,
    onTransferCashback: (String, Double?, Boolean, String) -> Unit,
    onAdjustCashback: (String, String, Double, String) -> Unit,
    onCreateAccount: (String, String, Double) -> Unit,
    onExport: () -> Unit
) {
    var selectedUserId by remember { mutableStateOf("") }
    var adjustAmount by remember { mutableStateOf("") }
    var adjustNote by remember { mutableStateOf("") }

    var cbAmount by remember { mutableStateOf("") }
    var cbNote by remember { mutableStateOf("") }

    var newUser by remember { mutableStateOf("") }
    var newPass by remember { mutableStateOf("") }
    var newInitBal by remember { mutableStateOf("0") }

    val selectedAccount = accounts.find { it.userId == selectedUserId }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
                Text("تصدير كل بيانات العملاء والطلبات (ملف)")
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("إنشاء حساب جديد في القاعدة", fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = newUser, onValueChange = { newUser = it }, label = { Text("اسم المستخدم") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newPass, onValueChange = { newPass = it }, label = { Text("كلمة المرور") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newInitBal, onValueChange = { newInitBal = it }, label = { Text("رصيد ابتدائي") }, modifier = Modifier.fillMaxWidth())
                    Button(
                        enabled = canExecute && newUser.isNotBlank() && newPass.isNotBlank(),
                        onClick = {
                            val bal = newInitBal.toDoubleOrNull() ?: 0.0
                            onCreateAccount(newUser.trim(), newPass.trim(), bal)
                            newUser = ""
                            newPass = ""
                            newInitBal = "0"
                        }
                    ) {
                        Text("إضافة حساب")
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("تعديل رصيد عميل (ID: ${selectedUserId.ifBlank { "اختر عميلاً" }})", fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = selectedUserId, onValueChange = { selectedUserId = it }, label = { Text("ID العميل") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = adjustAmount, onValueChange = { adjustAmount = it }, label = { Text("المبلغ") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = adjustNote, onValueChange = { adjustNote = it }, label = { Text("ملاحظة") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = canExecute && selectedUserId.isNotBlank() && (adjustAmount.toDoubleOrNull() ?: 0.0) > 0.0,
                            onClick = {
                                onAdjustBalance(selectedUserId.trim(), "add", adjustAmount.toDouble(), adjustNote)
                                adjustAmount = ""
                            }
                        ) { Text("إضافة رصيد +") }
                        OutlinedButton(
                            enabled = canExecute && selectedUserId.isNotBlank() && (adjustAmount.toDoubleOrNull() ?: 0.0) > 0.0,
                            onClick = {
                                onAdjustBalance(selectedUserId.trim(), "deduct", adjustAmount.toDouble(), adjustNote)
                                adjustAmount = ""
                            }
                        ) { Text("خصم رصيد -") }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "إدارة الكاش باك ونقله للرصيد" +
                            (selectedAccount?.let { " — المتاح: ${it.cashback}" } ?: ""),
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = cbAmount,
                        onValueChange = { cbAmount = it },
                        label = { Text("مبلغ الكاش باك") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cbNote,
                        onValueChange = { cbNote = it },
                        label = { Text("ملاحظة الكاش باك (اختياري)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = canExecute && selectedUserId.isNotBlank(),
                            onClick = {
                                onTransferCashback(selectedUserId.trim(), null, true, cbNote)
                                cbAmount = ""
                            }
                        ) { Text("نقل كل الكاش باك للرصيد") }
                        OutlinedButton(
                            enabled = canExecute && selectedUserId.isNotBlank() && (cbAmount.toDoubleOrNull() ?: 0.0) > 0.0,
                            onClick = {
                                onTransferCashback(selectedUserId.trim(), cbAmount.toDouble(), false, cbNote)
                                cbAmount = ""
                            }
                        ) { Text("نقل مبلغ للرصيد") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = canExecute && selectedUserId.isNotBlank() && (cbAmount.toDoubleOrNull() ?: 0.0) > 0.0,
                            onClick = {
                                onAdjustCashback(selectedUserId.trim(), "add", cbAmount.toDouble(), cbNote)
                                cbAmount = ""
                            }
                        ) { Text("إضافة كاش باك +") }
                        OutlinedButton(
                            enabled = canExecute && selectedUserId.isNotBlank() && (cbAmount.toDoubleOrNull() ?: 0.0) > 0.0,
                            onClick = {
                                onAdjustCashback(selectedUserId.trim(), "deduct", cbAmount.toDouble(), cbNote)
                                cbAmount = ""
                            }
                        ) { Text("خصم كاش باك -") }
                        OutlinedButton(
                            enabled = canExecute && selectedUserId.isNotBlank(),
                            onClick = {
                                onAdjustCashback(selectedUserId.trim(), "set", 0.0, cbNote)
                                cbAmount = ""
                            }
                        ) { Text("تصفير") }
                    }
                }
            }
        }

        items(accounts, key = { it.userId }) { acc ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("${acc.username} (${acc.userId})", fontWeight = FontWeight.Bold)
                        Text("الرصيد: ${acc.balance} | كاش باك: ${acc.cashback}")
                    }
                    Button(onClick = { selectedUserId = acc.userId }) {
                        Text("اختيار")
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogEditorTab(
    initialSections: List<CatalogSection>,
    canExecute: Boolean,
    onSaveCatalog: (List<CatalogSection>) -> Unit
) {
    val sectionsState = remember(initialSections) {
        mutableStateListOf<CatalogSection>().apply { addAll(initialSections) }
    }
    var selectedSectionIdx by remember { mutableIntStateOf(0) }

    if (sectionsState.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("لا توجد بيانات كتالوج محمّلة بعد — اضغط تحديث")
        }
        return
    }

    val safeIdx = selectedSectionIdx.coerceIn(0, sectionsState.lastIndex)
    val currentSection = sectionsState[safeIdx]

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(
                enabled = canExecute,
                onClick = { onSaveCatalog(sectionsState.toList()) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("حفظ تعديلات الكتالوج على السيرفر")
            }
        }

        item {
            ScrollableTabRow(selectedTabIndex = safeIdx) {
                sectionsState.forEachIndexed { idx, sec ->
                    Tab(
                        selected = idx == safeIdx,
                        onClick = { selectedSectionIdx = idx },
                        text = { Text(sec.title) }
                    )
                }
            }
        }

        items(currentSection.items.size) { itemIdx ->
            val item = currentSection.items[itemIdx]
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("ID: ${item.id}", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("مفعّل")
                            Switch(
                                checked = item.active,
                                onCheckedChange = { checked ->
                                    val updatedItems = currentSection.items.toMutableList()
                                    updatedItems[itemIdx] = item.copy(active = checked)
                                    sectionsState[safeIdx] = currentSection.copy(items = updatedItems)
                                }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = item.name,
                        onValueChange = { newName ->
                            val updatedItems = currentSection.items.toMutableList()
                            updatedItems[itemIdx] = item.copy(name = newName)
                            sectionsState[safeIdx] = currentSection.copy(items = updatedItems)
                        },
                        label = { Text("اسم الخدمة / اللعبة / البرنامج") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (item.packages.isEmpty()) {
                        val priceStr = item.price?.toString() ?: ""
                        OutlinedTextField(
                            value = priceStr,
                            onValueChange = { pText ->
                                val parsed = if (pText.isBlank()) null else pText.toDoubleOrNull()
                                val updatedItems = currentSection.items.toMutableList()
                                updatedItems[itemIdx] = item.copy(price = parsed)
                                sectionsState[safeIdx] = currentSection.copy(items = updatedItems)
                            },
                            label = { Text("السعر (اتركه فارغاً ليحدده الأدمن وقت الفحص)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text("الباقات (${item.packages.size}):", fontWeight = FontWeight.Bold)
                        item.packages.forEachIndexed { pkgIdx, pkg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = pkg.name,
                                    onValueChange = { newPkgName ->
                                        val updatedPkgs = item.packages.toMutableList()
                                        updatedPkgs[pkgIdx] = pkg.copy(name = newPkgName)
                                        val updatedItems = currentSection.items.toMutableList()
                                        updatedItems[itemIdx] = item.copy(packages = updatedPkgs)
                                        sectionsState[safeIdx] = currentSection.copy(items = updatedItems)
                                    },
                                    label = { Text("الباقة") },
                                    modifier = Modifier.weight(1.4f)
                                )
                                OutlinedTextField(
                                    value = pkg.price.toString(),
                                    onValueChange = { newPkgPrice ->
                                        val pVal = newPkgPrice.toDoubleOrNull() ?: pkg.price
                                        val updatedPkgs = item.packages.toMutableList()
                                        updatedPkgs[pkgIdx] = pkg.copy(price = pVal)
                                        val updatedItems = currentSection.items.toMutableList()
                                        updatedItems[itemIdx] = item.copy(packages = updatedPkgs)
                                        sectionsState[safeIdx] = currentSection.copy(items = updatedItems)
                                    },
                                    label = { Text("السعر") },
                                    modifier = Modifier.weight(0.8f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigVariablesTab(
    initialConfig: SiteConfig,
    canExecute: Boolean,
    onSaveConfig: (SiteConfig) -> Unit
) {
    var siteName by remember(initialConfig) { mutableStateOf(initialConfig.siteName) }
    var depositFee by remember(initialConfig) { mutableStateOf(initialConfig.depositFeeRate.toString()) }
    var topupFee by remember(initialConfig) { mutableStateOf(initialConfig.carrierTopupFeeRate.toString()) }
    var orderFee by remember(initialConfig) { mutableStateOf(initialConfig.orderShippingFeeRate.toString()) }
    var cashback by remember(initialConfig) { mutableStateOf(initialConfig.cashbackRate.toString()) }
    var strictLink by remember(initialConfig) { mutableStateOf(initialConfig.requireStrictTripleLink) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = siteName, onValueChange = { siteName = it }, label = { Text("اسم الموقع") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = depositFee, onValueChange = { depositFee = it }, label = { Text("نسبة الإيداع (مثال 0.02)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = topupFee, onValueChange = { topupFee = it }, label = { Text("نسبة شحن الرصيد للشركات الأربع (مثال 0.15)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = orderFee, onValueChange = { orderFee = it }, label = { Text("نسبة الأوردرات والخدمات (مثال 0.01)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cashback, onValueChange = { cashback = it }, label = { Text("نسبة الكاش باك (مثال 0.0025)") }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = strictLink, onCheckedChange = { strictLink = it })
                    Text("إلزام الاتصال الثلاثي الكامل قبل قبول أي طلب")
                }
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    enabled = canExecute,
                    onClick = {
                        onSaveConfig(
                            initialConfig.copy(
                                siteName = siteName.trim().ifBlank { initialConfig.siteName },
                                depositFeeRate = depositFee.toDoubleOrNull() ?: initialConfig.depositFeeRate,
                                carrierTopupFeeRate = topupFee.toDoubleOrNull() ?: initialConfig.carrierTopupFeeRate,
                                orderShippingFeeRate = orderFee.toDoubleOrNull() ?: initialConfig.orderShippingFeeRate,
                                cashbackRate = cashback.toDoubleOrNull() ?: initialConfig.cashbackRate,
                                requireStrictTripleLink = strictLink
                            )
                        )
                    }
                ) {
                    Text("حفظ المتغيرات والنسب")
                }
            }
        }
    }
}

@Composable
private fun LedgerHistoryTab(entries: List<AdminOrderItem>) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(entries) { it ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("${it.reqId} • ${it.productName.ifBlank { it.type.ifBlank { it.action } }} • ${statusArabicLabel(it.status)}", fontWeight = FontWeight.Bold)
                    Text("المستخدم: ${it.username} (${it.userId}) | المبلغ: ${if (it.total > 0) it.total else if (it.amount > 0) it.amount else it.net}")
                    if (it.replyText.isNotBlank()) Text("الرد: ${it.replyText}")
                }
            }
        }
    }
}

@Composable
private fun TxtFilesViewerTab() {
    val context = LocalContext.current
    var fileName by remember { mutableStateOf("") }
    var rawLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var parseError by remember { mutableStateOf("") }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                fileName = uri.lastPathSegment ?: "file.txt"
                val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
                } ?: ""
                rawLines = content.lines().filter { it.isNotBlank() }
                parseError = ""
            } catch (e: Exception) {
                parseError = "تعذر قراءة الملف: ${e.message}"
            }
        }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Button(
                onClick = { launcher.launch("text/plain") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("اختيار ملف txt من الموبايل (عرض فقط)")
            }
        }
        if (fileName.isNotBlank()) {
            item {
                Text("الملف المفتوح: $fileName (${rawLines.size} سطر)", fontWeight = FontWeight.Bold)
            }
        }
        if (parseError.isNotBlank()) {
            item {
                Text(parseError, color = MaterialTheme.colorScheme.error)
            }
        }
        items(rawLines.size) { idx ->
            val line = rawLines[idx]
            val isHeader = line.startsWith("===")
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = line,
                    modifier = Modifier.padding(10.dp),
                    fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun TripleLinkAndKeysTab(
    workerUrl: String,
    onWorkerUrlChange: (String) -> Unit,
    adminKey: String,
    onAdminKeyChange: (String) -> Unit,
    siteUrl: String,
    onSiteUrlChange: (String) -> Unit,
    link: TripleLinkStatus,
    bindings: Map<String, SiteBindingInfo>,
    onBindSiteKeys: (String, String, String, String, List<String>) -> Unit
) {
    var bindLabel by remember { mutableStateOf("موقع فرعي") }
    var bindRole by remember { mutableStateOf("operator") }

    val availablePerms = listOf(
        "all" to "كل الصلاحيات",
        "orders_view" to "عرض الطلبات",
        "orders_set_amount" to "تحديد مبلغ الطلب",
        "orders_confirm" to "تأكيد الطلبات",
        "orders_reject" to "رفض الطلبات",
        "customers_balance" to "تعديل رصيد العملاء",
        "customers_cashback" to "إدارة الكاش باك",
        "catalog_edit" to "تعديل الكتالوج",
        "wallets_edit" to "تعديل المحافظ"
    )
    val selectedPerms = remember { mutableStateMapOf("all" to true) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("حالة الاتصال الثلاثي (العميل / الوركر / APK)", fontWeight = FontWeight.Bold)
                    Text("العميل (الموقع): ${if (link.client.online) "متصل" else "غير متصل"}")
                    Text("السيرفر (الوركر): ${if (link.worker.online) "متصل" else "غير متصل"}")
                    Text("التطبيق (APK): ${if (link.apk.online) "متصل" else "غير متصل"}")
                    Text("جميع الأطراف متصلة: ${if (link.allConnected) "نعم" else "لا — التنفيذ متوقف"}")
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ربط الوركر واستخراج مفاتيح فرعية محددة الوظائف", fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = workerUrl, onValueChange = onWorkerUrlChange, label = { Text("رابط Cloudflare Worker") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = siteUrl, onValueChange = onSiteUrlChange, label = { Text("رابط الموقع / معرف الفرع المستهدف") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = adminKey, onValueChange = onAdminKeyChange, label = { Text("مفتاح الربط / التحكم") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = bindLabel, onValueChange = { bindLabel = it }, label = { Text("اسم الربط / الموظف") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = bindRole, onValueChange = { bindRole = it }, label = { Text("الدور (admin / operator / orders / customers)") }, modifier = Modifier.fillMaxWidth())

                    Text("تحديد وظائف المفتاح الفرعي:", fontWeight = FontWeight.Bold)
                    availablePerms.forEach { (permKey, permTitle) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = selectedPerms[permKey] == true,
                                onCheckedChange = { checked ->
                                    if (permKey == "all" && checked) {
                                        selectedPerms.clear()
                                        selectedPerms["all"] = true
                                    } else {
                                        selectedPerms["all"] = false
                                        selectedPerms[permKey] = checked
                                    }
                                }
                            )
                            Text(permTitle)
                        }
                    }

                    Button(
                        onClick = {
                            val chosen = selectedPerms.filterValues { it }.keys.toList().ifEmpty { listOf("orders_view") }
                            onBindSiteKeys(siteUrl.trim(), bindLabel.trim(), adminKey.trim(), bindRole.trim(), chosen)
                        }
                    ) {
                        Text("حفظ / استخراج مفتاح الربط")
                    }
                    Text("المواقع والمفاتيح المسجلة: ${bindings.size}")
                    bindings.values.forEach { b ->
                        Text("• ${b.label} (${b.siteUrl}) — [${b.permissions.joinToString(", ")}]", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private val WALLET_LABELS = linkedMapOf(
    "vf_cash" to "فودافون كاش",
    "instapay" to "إنستا باي",
    "or_cash" to "أورانج كاش",
    "et_cash" to "اتصالات كاش",
    "we_pay" to "WE Pay"
)

@Composable
private fun WalletsTab(
    wallets: Map<String, String>,
    canExecute: Boolean,
    onSaveWallets: (Map<String, String>) -> Unit
) {
    val fields = remember(wallets) {
        val m = mutableStateMapOf<String, String>()
        WALLET_LABELS.keys.forEach { m[it] = wallets[it] ?: "" }
        wallets.forEach { (k, v) -> if (!WALLET_LABELS.containsKey(k)) m[k] = v }
        m
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                text = "أرقام المحافظ اللي بتظهر للعميل. الحقل الفاضي = المحفظة مش ظاهرة للعميل.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        items(fields.keys.toList()) { key ->
            OutlinedTextField(
                value = fields[key] ?: "",
                onValueChange = { fields[key] = it },
                label = { Text(WALLET_LABELS[key] ?: key) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Button(
                enabled = canExecute,
                onClick = { onSaveWallets(fields.toMap()) }
            ) {
                Text("حفظ المحافظ")
            }
        }
    }
}

private fun csvCell(v: String): String = "\"" + v.replace("\"", "\"\"") + "\""

private fun buildExportText(snapshot: AdminSnapshot): String {
    val sb = StringBuilder()
    sb.append("=== العملاء ===\n")
    sb.append("userId,username,balance,cashback\n")
    snapshot.accounts.forEach { a ->
        sb.append("${csvCell(a.userId)},${csvCell(a.username)},${a.balance},${a.cashback}\n")
    }
    sb.append("\n=== الطلبات ===\n")
    sb.append("reqId,userId,username,type,status,amount,net,paid,createdAt,details\n")
    (snapshot.queue + snapshot.ledger).forEach { o ->
        val det = o.details.entries.joinToString(" | ") { "${it.key}=${it.value}" }
        sb.append(
            "${csvCell(o.reqId)},${csvCell(o.userId)},${csvCell(o.username)},${csvCell(o.type.ifBlank { o.action })}," +
            "${csvCell(o.status)},${o.amount},${o.net},${o.paid},${csvCell(o.time)},${csvCell(det)}\n"
        )
    }
    return sb.toString()
}

private fun shareExport(context: android.content.Context, snapshot: AdminSnapshot) {
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_SUBJECT, "بيانات شحنة ماكس")
        putExtra(android.content.Intent.EXTRA_TEXT, buildExportText(snapshot))
    }
    context.startActivity(android.content.Intent.createChooser(intent, "حفظ / مشاركة الملف"))
}
