package com.sh7namax.admin

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import com.sh7namax.admin.network.*
import com.sh7namax.admin.ui.MainAdminScreen

private fun sample():AdminSnapshot {
    val users=listOf("ياسمين حسن","عمر علي","نور محمد","أحمد عادل").mapIndexed { i,name ->
        CustomerAccount(userId="ID-120${71+i}",username="user${i+1}@example.invalid", displayName=name,balance=250.0+i*40,cashback=12.50+i)
    }
    val now=System.currentTimeMillis();val diff=now-SystemClock.elapsedRealtime()
    fun order(i:Int,title:String,status:String,price:Double,seconds:Long):AdminOrderItem {
        val dep=status=="pending";val u=users[i];val fee=price*(if(dep).02 else .01)
        return AdminOrderItem(reqId="DEMO-810${i+1}",type=if(dep)"deposit" else "service",action=if(dep)"deposit_request" else "order_create",userId=u.userId,username=u.username,productName=title,status=status,amount=price,net=price,fee=fee,total=price+fee,paid=price+fee,method=if(dep)"vf_cash" else "",wallet=if(dep)"01000000000" else "",number=if(dep)"" else "0000012$i",details=if(dep)emptyMap() else mapOf("رقم الخدمة" to "0000012$i"),clockOffset=diff,expiresAtMs=now+seconds*1000,time=java.time.Instant.now().toString())
    }
    val sections=listOf(CatalogSection(id="landline",title="الخط الأرضي",items=listOf(CatalogItem(id="bill",name="فاتورة الخط الأرضي"))),CatalogSection(id="games",title="شحن الألعاب",flow="one_step",items=listOf(CatalogItem(id="stars",name="نجوم السماء",packages=listOf(CatalogPackage(id="p1",name="باقة 500 نجمة",price=50.0))))))
    return AdminSnapshot(ok=true,accounts=users,catalog=sections,link=TripleLinkStatus(true,TripleLinkEndpoint(true),TripleLinkEndpoint(true),TripleLinkEndpoint(true)),queue=listOf(order(0,"","pending",100.0,530),order(1,"فاتورة الإنترنت الأرضي","checking",0.0,245),order(2,"باقة 500 نجمة","awaiting_admin",50.0,52),order(3,"فاتورة الخط الأرضي","ready",95.0,763)))
}
class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        setContent {
            var snap by remember { mutableStateOf(sample()) }
            var info by remember { mutableStateOf("معاينة محلية • تحديث يعيد الأمثلة") }
            fun decide(id:String,status:String,reply:String){
                val o=snap.queue.firstOrNull{it.reqId==id}?:return
                if(SystemClock.elapsedRealtime()+o.clockOffset>=o.expiresAtMs)return
                val accounts=snap.accounts.map{a->if(a.userId!=o.userId||status!="confirmed") a else if(o.type=="deposit")a.copy(balance=a.balance+o.net,cashback=a.cashback+o.net*snap.config.cashbackRate) else a.copy(balance=a.balance-o.total)}
                snap=snap.copy(accounts=accounts,queue=snap.queue-o,ledger=listOf(o.copy(status=status,replyText=reply))+snap.ledger);info="معاينة • تم تسجيل القرار محليًا"
            }
            fun adjust(id:String,db:Double,dc:Double){snap=snap.copy(accounts=snap.accounts.map{if(it.userId==id)it.copy(balance=it.balance+db,cashback=it.cashback+dc)else it});info="معاينة • التعديل محلي فقط"}
            MainAdminScreen(workerUrl="",siteUrl="",adminKey="",onWorkerUrlChange={},onSiteUrlChange={},onAdminKeyChange={},snapshot=snap,isLoading=false,statusBanner=info,
                onRefresh={snap=sample();info="معاينة محلية • تمت إعادة الأمثلة"},
                onOrderSetAmount={id,n->snap=snap.copy(queue=snap.queue.map{o->if(o.reqId!=id)o else o.copy(status="ready",amount=n,fee=n*.01,total=n*1.01,expiresAtMs=System.currentTimeMillis()+(snap.config.orderTimers["payment"]?:900)*1000L)})},
                onOrderConfirm={decide(it,"confirmed","تم التنفيذ")},onOrderReject={id,r->decide(id,"rejected",r)},onResolveOrder={id,d,r,_->decide(id,d,r.orEmpty())},
                onAdjustBalance={id,m,n,_->adjust(id,if(m=="add")n else -n,0.0)},
                onAdjustCashback={id,m,n,_->adjust(id,0.0,when(m){"set"-> -snap.accounts.first{it.userId==id}.cashback;"add"->n;else-> -n})},
                onTransferCashback={id,n,all,_->val amount=if(all)snap.accounts.first{it.userId==id}.cashback else n?:0.0;adjust(id,amount,-amount)},
                onCreateAccount={_,_,_->info="إنشاء الحسابات غير متاح في المعاينة"},onBindSiteKeys={_,_,_,_,_->info="المعاينة بدون اتصال"},
                onSaveCatalog={x->snap=snap.copy(catalog=x);true to "محفوظ داخل المعاينة فقط"},onSaveConfig={x->snap=snap.copy(config=x)},onSaveWallets={w->snap=snap.copy(wallets=w)},
                onSaveTimers={t->snap=snap.copy(config=snap.config.copy(orderTimers=t));true},onSavePromos={raw->snap=snap.copy(config=snap.config.copy(promotionsJson=raw));true})
        }
    }
}
