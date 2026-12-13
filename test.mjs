import {Miniflare} from 'miniflare';
import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';
import {webcrypto} from 'node:crypto';
if(!globalThis.crypto)globalThis.crypto=webcrypto;
import {handleOrder,expireDue} from './orders.mjs';
const mf=new Miniflare({modules:true,compatibilityDate:"2024-11-01",script:`export default {fetch(){return new Response("local")}}`,kvNamespaces:['SH7NA_KV'],d1Databases:['DB']});
try{
 const db=await mf.getD1Database('DB');
 for(const f of ['schema-test.sql','migration.sql','migration.sql']){
  const sql=readFileSync(f,'utf8').replace(/^--.*$/gm,'').trim().replace(/\n\s+/g,' ').replace(/\nEND;/g,' END;');
  for(const stmt of sql.split(/;\s*(?=CREATE )/))await db.prepare(stmt).run();
 }
 await db.prepare("INSERT INTO accounts(userId,username,password,balance) VALUES ('u','test','',50)").run();
 const bal=async()=>await db.prepare('SELECT balance,cashback FROM accounts').first();
 const cfg={catalog:{sections:[{id:'net',flow:'two_step',items:[{id:'i',name:'net'}]},{id:'game',flow:'one_step',items:[{id:'i',name:'game',packages:[{id:'p',price:10}]}]}]},timers:{deposit:90,payment:135,approval:300}};
 const user={userId:'u'},admin={isAdmin:true};
 const call=(actor,action,reqId,opts={})=>handleOrder(db,actor,{action,reqId,...opts},cfg);
 const deposit=id=>call(user,'deposit_request',id,{wallet:'01000000000',method:'test',net:100});
 const service=()=>call(user,'order_create',null,{section:'net',number:'12345678',itemId:'i'});
 const get=async id=>(await call(user,'order_status',id)).order;
 const first=await Promise.all([service(),service()]);assert.equal(first.filter(x=>x.ok).length,1);assert(first.some(x=>x.code==='ACTIVE_OP'));
 const id=first.find(x=>x.ok).reqId;
 const ready=(await call(admin,'order_set_amount',id,{amount:100})).order;assert.equal(ready.total,101);assert.equal(ready.expiresAtMs-ready.stageStartedAtMs,135000);
 assert.equal((await call(user,'order_pay',id)).missing,51);const d=await deposit('dep-1');assert.equal(d.order.paid,102);assert.equal(d.order.cashback,.25);assert.equal((await get(id)).expiresAtMs,ready.expiresAtMs);
 assert.equal((await deposit('dep-2')).code,'ACTIVE_OP');assert.deepEqual(await bal(),{balance:50,cashback:0});
 let results=await Promise.all([call(admin,'confirm_order','dep-1'),call(admin,'confirm_order','dep-1')]);assert.equal(results.filter(r=>r.ok).length,1);assert.deepEqual(await bal(),{balance:150,cashback:.25});
 const approval=(await call(user,'order_pay',id)).order;assert.equal(approval.expiresAtMs-approval.stageStartedAtMs,300000);assert.equal((await bal()).balance,150);
 assert((await call(admin,'order_confirm',id)).ok);assert.equal((await bal()).balance,49);
 const direct=await call(user,'order_create',null,{section:'game',itemId:'i',packageId:'p',number:'12345678'});assert.equal(direct.order.total,10.1);assert((await call(admin,'order_reject',direct.reqId)).ok);
 cfg.timers.deposit=1;cfg.timers.inspection=1;await deposit('dep-3');const last=await service();await new Promise(r=>setTimeout(r,1200));assert.equal((await call(admin,'confirm_order','dep-3')).code,'EXPIRED');await expireDue(db);assert.equal((await get(last.reqId)).status,'expired');assert.equal((await db.prepare("SELECT json_extract(data,'$.status') as status FROM ledger WHERE reqId='dep-3'").first()).status,'expired');assert.deepEqual(await bal(),{balance:49,cashback:.25});
 const {orderRoute}=await import('./bridge.mjs'); const route=await orderRoute({env:{DB:db,SH7NA_KV:{get:async()=>null}},action:'order_status',body:{},params:new URLSearchParams({reqId:id}),actor:user,jsonResponse:(data,status)=>({data,status})});assert.equal(route.status,200);assert.equal(route.data.order.status,'confirmed');
 const kv=await mf.getKVNamespace('SH7NA_KV');
 const timers={deposit:25,inspection:45,payment:60,approval:120,direct:75};
 await kv.put('ui_config',JSON.stringify({orderTimers:timers}));
 await kv.put('catalog',JSON.stringify(cfg.catalog));
 const via=async(actor,action,body)=>orderRoute({env:{DB:db,SH7NA_KV:kv},actor,action,body,params:new URLSearchParams(),jsonResponse:r=>r});
 function check(r,key){assert(r.ok,JSON.stringify(r));assert.equal(r.order.expiresAtMs-r.order.stageStartedAtMs,timers[key]*1000);return r.reqId}
 const x=check(await via(user,'order_create',{section:'net',number:'12345678',itemId:'i'}),'inspection');
 check(await via(admin,'order_set_amount',{reqId:x,amount:10}),'payment');
 check(await via(user,'order_pay',{reqId:x}),'approval');
 check(await via(user,'deposit_request',{reqId:'dep-5',method:'test',wallet:'01000000000',net:50}),'deposit');
 await via(admin,'order_reject',{reqId:x});
 check(await via(user,'order_create',{section:'game',itemId:'i',packageId:'p',number:'12345678'}),'direct');
 assert.deepEqual(await bal(),{balance:49,cashback:.25});
 console.log('PASS — D1 + KV through bridge: five custom stage durations');
 console.log('PASS — D1 local: creation race, quotes, parallel deposit, double approval, payment, catalog, rejection, timeout, ledger');
}finally{await mf.dispose()}
