package com.sh7namax.admin.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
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
    "awaiting_admin" -> "بانتظار تأكيد الإدارة"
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
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val canExecute = snapshot.link.allConnected || !snapshot.config.requireStrictTripleLink
    val context = LocalContext.current
    val more = listOf(7 to "محافظ الإيداع", 3 to "المتغيرات والرسوم",5 to "عرض ملفات TXT",6 to "الاتصال والمفاتيح")
    val pages = listOf(0 to "الطلبات",1 to "العملاء",2 to "الكتالوج",4 to "السجل",10 to "المزيد")
    val symbols=listOf(Icons.Default.List,Icons.Default.Person,Icons.Default.ShoppingCart,Icons.Default.DateRange,Icons.Default.MoreVert)
    val parent = if(more.any{it.first==selectedTab}) 10 else selectedTab
    BackHandler(selectedTab!=0){selectedTab=if(parent==10&&selectedTab!=10)10 else 0}
    val scheme=darkColorScheme(primary=Color(0xFFBBA4FF),onPrimary=Color(0xFF251643),primaryContainer=Color(0xFF3A2865),onPrimaryContainer=Color(0xFFE5DAFF),secondaryContainer=Color(0xFF392859),onSecondaryContainer=Color(0xFFD9CAFF),background=Color(0xFF0D0E19),surface=Color(0xFF161827),surfaceVariant=Color(0xFF1B1E30),onSurface=Color(0xFFF4F2FE),onBackground=Color(0xFFF4F2FE),onSurfaceVariant=Color(0xFFC0C2D6),outline=Color(0xFF5E5D76),error=Color(0xFFFF9B9B))
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl){
    MaterialTheme(colorScheme=scheme){
    Scaffold(containerColor=scheme.background,bottomBar={
        NavigationBar(containerColor=scheme.surface,tonalElevation=0.dp){
            pages.forEachIndexed{idx,(page,label)->
                NavigationBarItem(selected=parent==page,onClick={selectedTab=page},
                    icon={Icon(symbols[idx],null)},label={Text(label,maxLines=1,fontSize=11.sp)})
            }
        }
    }) { padding ->
    Column(Modifier.padding(padding).fillMaxSize().imePadding().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=54.dp),verticalAlignment=Alignment.CenterVertically){
            if(parent==10 && selectedTab!=10){
                IconButton(onClick={selectedTab=10}){ Icon(Icons.Default.ArrowForward,"رجوع") }
                Text(more.first{it.first==selectedTab}.second,modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold)
            }else{
                Icon(Icons.Default.Star,null,tint=scheme.primary,modifier=Modifier.size(28.dp))
                Text("Sh7naMax",fontSize=20.sp,fontWeight=FontWeight.ExtraBold,modifier=Modifier.weight(1f))
                TextButton(onClick={selectedTab=6}){
                    Text(when{ !snapshot.ok->"● غير متصل";snapshot.link.allConnected->"● متصل";else->"● اتصال جزئي"},color=when{!snapshot.ok->scheme.error;snapshot.link.allConnected->mint;else->peach},fontSize=12.sp)
                }
            }
            IconButton(onClick=onRefresh,enabled=!isLoading){ if(isLoading) CircularProgressIndicator(Modifier.size(21.dp),strokeWidth=2.dp) else Icon(Icons.Default.Refresh,"تحديث") }
        }
        if(statusBanner.isNotBlank() && statusBanner!="تمت المزامنة") Text(statusBanner,style=MaterialTheme.typography.bodySmall,color=if(snapshot.ok)scheme.primary else scheme.error,maxLines=3,overflow=TextOverflow.Ellipsis)
        if(!canExecute)Text("التنفيذ متوقف لحين اكتمال الاتصال الثلاثي",color=peach,fontSize=13.sp)
        Box(Modifier.fillMaxWidth().weight(1f)){
        when (selectedTab) {
            10 -> LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=18.dp)){
                item { Heading("المزيد","إدارة المتجر والإعدادات") }
                items(more){(id,title)->
                    Surface(onClick={selectedTab=id},shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()){
                        Row(Modifier.padding(18.dp),verticalAlignment=Alignment.CenterVertically){Text(title,modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold); Icon(Icons.Default.KeyboardArrowLeft,null,tint=scheme.primary)}
                    }
                }
            }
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

}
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
    var term by rememberSaveable{mutableStateOf("")}
    var expanded by rememberSaveable{mutableStateOf("")}
    var filter by rememberSaveable{mutableIntStateOf(0)}
    val filtered=orders.filter{o -> o.matches(term) && when(filter){1->o.type=="deposit";2->o.status=="checking";3->o.status=="awaiting_admin";4->o.status=="ready";else->true}}
    val perOrderAmounts = remember { mutableStateMapOf<String, String>() }
    val perOrderRejectReason = remember { mutableStateMapOf<String, String>() }

    if (orders.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("لا توجد طلبات نشطة حالياً")
        }
        return
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Heading("الطلبات (${orders.size})","اضغط على طلب لمراجعة تفاصيله")
            FindBox(term,"رقم الطلب أو العميل أو الهاتف"){term=it}
            Filters(listOf("الكل","الإيداع","الفحص","للتأكيد","انتظار الدفع"),filter){filter=it}
        }
        if(filtered.isEmpty())item { Hint("لا توجد نتائج مطابقة") }
        items(filtered, key = { it.reqId.ifBlank { it.hashCode().toString() } }) { ord ->
            val isNewOrderFlow = ord.action == "order_create" ||
                ord.status in setOf("checking", "ready", "awaiting_admin")

            val opened=expanded==ord.reqId
            Surface(shape=RoundedCornerShape(18.dp),border=BorderStroke(1.dp,if(opened)MaterialTheme.colorScheme.primary else Color(0xFF2C2D44)),modifier=Modifier.fillMaxWidth()){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                    Column(Modifier.fillMaxWidth().clickable{expanded=if(opened)"" else ord.reqId},verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(statusArabicLabel(ord.status),color=if(ord.type=="deposit")mint else peach,style=MaterialTheme.typography.bodySmall)
                        Row {Text(ord.orderTitle(),Modifier.weight(1f),fontWeight=FontWeight.Bold);Text(ord.priceLabel(),color=MaterialTheme.colorScheme.primary)}
                        Text(ord.username,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Row{Text("#${ord.reqId.takeLast(8)}",Modifier.weight(1f));Text(if(opened)"إخفاء التفاصيل" else "تفاصيل الطلب",color=MaterialTheme.colorScheme.primary)}
                    }
                    if(opened){
                    HorizontalDivider()
                    SelectionContainer {Column {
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

                    }}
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
    var selected by rememberSaveable {mutableStateOf("")}
    var search by rememberSaveable {mutableStateOf("")}
    var create by remember {mutableStateOf(false)}
    val acc=accounts.find{it.userId==selected}
    BackHandler(acc!=null||create){selected="";create=false}
    if(acc==null&&!create){
        val matches=remember(accounts,search){accounts.filter{a-> listOf(a.username,a.userId,a.displayName).any{it.contains(search.trim(),true)}}}
        LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=20.dp)){
            item {
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("العملاء (${accounts.size})",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=21.sp)
                    TextButton(onClick=onExport){Text("تصدير")}
                    TextButton(onClick={create=true}){Text("+ حساب")}
                }
                FindBox(search,"الاسم أو البريد أو معرّف العميل"){search=it}
            }
            if(matches.isEmpty())item{Hint("لا يوجد عملاء لعرضهم")}
            items(matches,key={it.userId}){a->
                Surface(onClick={selected=a.userId},shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text(a.displayName.ifBlank{a.username},Modifier.weight(1f),fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Icon(Icons.Default.KeyboardArrowLeft,null,tint=MaterialTheme.colorScheme.primary)
                        }
                        Text(a.username,style=MaterialTheme.typography.bodySmall)
                        Text("الرصيد ${egp(a.balance)}   •   كاش باك ${egp(a.cashback)}",color=mint,fontSize=13.sp)
                    }
                }
            }
        }
        return
    }
    if(create){
        var email by remember{mutableStateOf("")};var pass by remember{mutableStateOf("")};var amount by remember{mutableStateOf("0")}
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            TextButton(onClick={create=false}){Text("رجوع للعملاء")}
            Heading("إضافة حساب","يتطلب دعم إنشاء الحساب من خادم الإدارة")
            OutlinedTextField(email,{email=it},Modifier.fillMaxWidth(),label={Text("البريد الإلكتروني")},singleLine=true)
            OutlinedTextField(pass,{pass=it},Modifier.fillMaxWidth(),label={Text("كلمة المرور")},singleLine=true,visualTransformation=PasswordVisualTransformation())
            AmountBox(amount,"الرصيد الابتدائي"){amount=it}
            Button(modifier=Modifier.fillMaxWidth(),enabled=canExecute&&email.isNotBlank()&&pass.isNotBlank()&&amount.toDoubleOrNull()!=null,onClick={onCreateAccount(email.trim(),pass.trim(),amount.toDouble());create=false}){Text("إنشاء الحساب")}
        }
        return
    }
    if(acc==null)return
    key(acc.userId){
        var mode by remember{mutableIntStateOf(0)}
        var value by remember{mutableStateOf("")};var note by remember{mutableStateOf("")}
        var confirm by remember(acc.balance,acc.cashback){mutableStateOf(false)}
        val ops=listOf("إضافة رصيد","خصم رصيد","إضافة كاش باك","خصم كاش باك","نقل مبلغ من الكاش باك للرصيد","نقل كل الكاش باك للرصيد","تصفير الكاش باك")
        val amount=if(mode>=5)acc.cashback else value.toDoubleOrNull()?:0.0
        val ok=canExecute&&amount>0.0 && when(mode){1->amount<=acc.balance;3,4->amount<=acc.cashback;else->true}
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            TextButton(onClick={selected=""}){Text("رجوع للعملاء")}
            SelectionContainer{Heading(acc.username,acc.userId)}
            Surface(shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Fact("الرصيد الحالي",egp(acc.balance));Fact("الكاش باك",egp(acc.cashback))
                }
            }
            Choice("العملية",mode.toString(),ops.indices.associate{it.toString() to ops[it]}){mode=it.toInt();value="";note=""}
            if(mode<5)AmountBox(value,"المبلغ بالجنيه"){value=it}
            OutlinedTextField(note,{note=it},Modifier.fillMaxWidth(),label={Text("ملاحظة (اختياري)")})
            if(amount>0&&!ok&&canExecute)Text("المبلغ يتجاوز المتاح",color=peach)
            Button(onClick={confirm=true},enabled=ok,modifier=Modifier.fillMaxWidth()){Text("مراجعة العملية")}
        }
        if(confirm)ConfirmAction(ops[mode],"${acc.username}\n${acc.userId}\nالمبلغ: ${egp(amount)}\n$note",ok,{confirm=false}){
            when(mode){
                0,1->onAdjustBalance(acc.userId,if(mode==0)"add" else "deduct",amount,note)
                2,3->onAdjustCashback(acc.userId,if(mode==2)"add" else "deduct",amount,note)
                4,5->onTransferCashback(acc.userId,if(mode==5)null else amount,mode==5,note)
                6->onAdjustCashback(acc.userId,"set",0.0,note)
            }
            confirm=false;value="";note="";mode=0
        }
    }
}

private val mint=Color(0xFF62E1C0)
private val peach=Color(0xFFFFB293)
private fun egp(amount:Double)=String.format(java.util.Locale.US,"%.2f ج.م",amount)
private fun AdminOrderItem.matches(q:String)=listOf(reqId,userId,username,number,phone,wallet,productName).any{it.contains(q.trim(),true)}
private fun AdminOrderItem.orderTitle()=if(type=="deposit")"إيداع محفظة" else productName.ifBlank{ "طلب خدمة" }
private fun AdminOrderItem.priceLabel()=when{type=="deposit"->egp(net);total>0->egp(total);amount>0->egp(amount);else->"لم يُحدّد"}
@Composable private fun Fact(label:String,detail:String){
    Row(Modifier.fillMaxWidth()){Text(label,Modifier.weight(1f));Text(detail,fontWeight=FontWeight.Bold,color=mint)}
}
@Composable private fun Hint(v:String){Text(v,Modifier.padding(vertical=18.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)}
@Composable private fun Heading(title:String,small:String){Column {Text(title,fontWeight=FontWeight.Bold,fontSize=20.sp);Text(small,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}}
@Composable private fun Filters(labels:List<String>,choice:Int,pick:(Int)->Unit){
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        labels.forEachIndexed{i,v->FilterChip(selected=i==choice,onClick={pick(i)},label={Text(v)})}
    }
}
@Composable private fun FindBox(text:String,hint:String,onChange:(String)->Unit){
    OutlinedTextField(value=text,onValueChange=onChange,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),singleLine=true,
        leadingIcon={Icon(Icons.Default.Search,null)},placeholder={Text(hint,fontSize=13.sp)},trailingIcon={if(text.isNotBlank())IconButton(onClick={onChange("")}){Icon(Icons.Default.Close,"مسح البحث")}})
}
@Composable private fun AmountBox(value:String,label:String,change:(String)->Unit){
    OutlinedTextField(value=value,onValueChange={v->val normalized=v.map{if(it.isDigit())it.digitToInt().digitToChar() else if(it=='٫'||it==',')'.' else it}.joinToString("");if(Regex("[0-9]{0,8}(\\.[0-9]{0,2})?").matches(normalized))change(normalized)},modifier=Modifier.fillMaxWidth(),singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),label={Text(label)})
}
@Composable private fun ConfirmAction(title:String,detail:String,enabled:Boolean,dismiss:()->Unit,commit:()->Unit){
    AlertDialog(onDismissRequest=dismiss,title={Text(title)},text={Text(if(enabled)detail else "القرار لم يعد متاحًا. راجع حالة الطلب والاتصال.")},confirmButton={Button(enabled=enabled,onClick=commit){Text("تأكيد")}},dismissButton={TextButton(onClick=dismiss){Text("إلغاء")}})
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
    var q by rememberSaveable{mutableStateOf("")}
    var filter by rememberSaveable{mutableIntStateOf(0)}
    val rows=entries.filter{it.matches(q)&&(filter==0||it.status==listOf("","confirmed","rejected","expired")[filter])}
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Heading("سجل الطلبات","${rows.size} من ${entries.size} طلبًا محمّلًا") }
        item { FindBox(q,"ابحث بالطلب أو العميل"){q=it};Filters(listOf("الكل","مؤكد","مرفوض","منتهي"),filter){filter=it} }
        if(rows.isEmpty()) item { Hint("لا توجد نتائج") }
        items(rows) { it ->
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
                    OutlinedTextField(visualTransformation=PasswordVisualTransformation(),singleLine=true,value = adminKey, onValueChange = onAdminKeyChange, label = { Text("مفتاح الربط / التحكم") }, modifier = Modifier.fillMaxWidth())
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

@Composable private fun Choice(label:String,key:String,options:Map<String,String>,select:(String)->Unit){
    var expanded by remember { mutableStateOf(false) }
    Box { OutlinedButton(onClick={expanded=true}){Text("$label: ${options[key]} ▾")}
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){options.forEach{(k,v)->DropdownMenuItem(text={Text(v)},onClick={select(k);expanded=false})}}
    }
}
