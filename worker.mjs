import {walletActions,walletDecision} from './wallet.mjs';
import {validateCatalog} from './catalog.mjs';
// STAGING. Use a separate D1 and KV, never the live accounts database.
import {accounts,identify,customerData} from './accounts.mjs';
import {orderRoute,expireDue,validateTimers} from './bridge.mjs';
const catalogDefault={sections:[{id:'landline_phone',title:'الخط الأرضي',flow:'two_step',items:[{id:'line',name:'فاتورة الخط الأرضي',active:true,price:null,feeKind:'product'}]}]};
const read=(env,k)=>env.SH7NA_KV.get(k,'json');
const options={rates:{cashbackRate:.0025,depositFeeRate:.02,carrierTopupFeeRate:.15,orderShippingFeeRate:.01,minDepositAmount:5,maxDepositAmount:10000},orderTimers:validateTimers()};
export default {
 async fetch(request,env){
  const headers={'Access-Control-Allow-Origin':env.WEB_ORIGIN||'https://sh7namax.github.io','Access-Control-Allow-Headers':'Content-Type,X-Session-Id','Access-Control-Allow-Methods':'GET,POST,OPTIONS','Cache-Control':'no-store'};
  const reply=(data,status=200)=>Response.json({...data,serverNowMs:Date.now()},{headers,status});
  if(request.method==='OPTIONS')return new Response(null,{status:204,headers});
  if(env.STAGE!=='test')return reply({ok:false,error:'نسخة تجريبية فقط'},503);
  try{
   const post=request.method==='POST',body=post?await request.json():{},params=new URL(request.url).searchParams;
   const action=String(post?body.action||'':params.get('action')||'');
   if(!post&&!['','status','order_status','active_orders','catalog_get'].includes(action))return reply({ok:false},405);
   const db=env.DB,admin=!!env.ADMIN_KEY&&request.headers.get('X-Admin-Key')===env.ADMIN_KEY;
   if(action==='admin_check')return reply({ok:true,admin});
   const auth=await accounts(env,body,reply,request);if(auth)return auth;
   if(action==='client_heartbeat'){
    await db.prepare("INSERT INTO kvstore(key,value) VALUES('client_heartbeat',?) ON CONFLICT(key) DO UPDATE SET value=excluded.value").bind(JSON.stringify({lastSeen:Date.now(),siteUrl:body.siteUrl||''})).run();return reply({ok:true});
   }
   const uid=await identify(db,request);
   if(request.headers.has('X-Session-Id')&&!uid&&!admin)return reply({ok:false,code:'LOGIN_REQUIRED',error:'سجّل الدخول مجددًا'},401);
   const ord=await orderRoute({env,action,body,params,actor:{isAdmin:admin,userId:uid},catalogDefault,jsonResponse:reply});if(ord)return ord;
   const config=await read(env,'ui_config')||options;
   if(action==='catalog_get')return reply({ok:true,catalog:await read(env,'catalog')||catalogDefault,rates:config.rates});
   const wallets=await read(env,'wallets')||{};
   if(['status','','sync_state'].includes(action)){
    const data={ok:true,online:true,config,wallets,worker:{online:true,lastSeen:Date.now()}};
    if(uid)Object.assign(data,await customerData(db,uid));
    if(admin){
     await expireDue(db);
     const beat=JSON.parse((await db.prepare("SELECT value FROM kvstore WHERE key='client_heartbeat'").first())?.value||'{}');
     data.client={...beat,online:Date.now()-(beat.lastSeen||0)<35000};
     data.customers=(await db.prepare('SELECT userId,username,displayName,balance,cashback,createdAt,updatedAt FROM accounts').all()).results;
     const rows=await db.prepare(`SELECT data FROM orders WHERE status IN ('pending','ready','checking','awaiting_admin') OR reqId IN (SELECT reqId FROM orders ORDER BY updatedAt DESC LIMIT 300) ORDER BY createdAt DESC`).all();
     data.orders=rows.results.map(x=>JSON.parse(x.data)).filter(o=>o.clockVersion===1);
    }
    return reply(data);
   }
   if(!admin)return reply({ok:false,error:'العملية غير متاحة في نسخة الاختبار'},403);
   if(walletActions.has(action))return walletDecision(db,body,reply);
   if(action==='update_config'&&body.config){
    const patch=body.config;
    let orderTimers;try{orderTimers=validateTimers({...config.orderTimers,...patch.orderTimers})}catch{return reply({ok:false,error:'المدة غير صحيحة'},400)}
    const value={...config,...patch,orderTimers,rates:{...config.rates,...patch.rates}};
    await env.SH7NA_KV.put('ui_config',JSON.stringify(value));return reply({ok:true,config:value});
   }
   if(action==='catalog_set'&&Array.isArray(body.catalog?.sections)){
    const problem=validateCatalog(body.catalog); if(problem)return reply({ok:false,error:problem},400);
    await env.SH7NA_KV.put('catalog',JSON.stringify(body.catalog));return reply({ok:true,catalog:body.catalog});
   }
   if(action==='update_wallets'&&body.wallets){const value={...wallets,...body.wallets};await env.SH7NA_KV.put('wallets',JSON.stringify(value));return reply({ok:true,wallets:value})}
   return reply({ok:false,error:'العملية غير مدمجة في إصدار الاختبار'},404);
  }catch{return reply({ok:false,error:'تعذّر إكمال العملية في بيئة الاختبار'},500)}
 },
 async scheduled(event,env){
  if(env.STAGE!=='test')return;
  await expireDue(env.DB);
  await env.DB.batch([env.DB.prepare('DELETE FROM mail_requests WHERE issued<?').bind(Date.now()-86400000),env.DB.prepare('DELETE FROM app_logins WHERE untilMs<?').bind(Date.now())]);
 }
};
