import {createRequire} from 'node:module';
const {chromium}=createRequire(import.meta.url)('playwright');
import {Miniflare} from 'miniflare';
import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';
import {orderRoute} from './bridge.mjs';
const mf=new Miniflare({modules:true,compatibilityDate:'2024-11-01',script:`export default {fetch(){return new Response('local')}}`,kvNamespaces:['SH7NA_KV'],d1Databases:['DB']});
const browser=await chromium.launch({args:['--no-sandbox']});
try{
 const db=await mf.getD1Database('DB');
 for(const f of ['schema-test.sql','migration.sql']){
  const sql=readFileSync(f,'utf8').replace(/^--.*$/gm,'').trim().replace(/\n\s+/g,' ').replace(/\nEND;/g,' END;');
  for(const stmt of sql.split(/;\s*(?=CREATE )/))await db.prepare(stmt).run();
 }
 const account={userId:'demo',username:'demo',balance:50,cashback:0};
 await db.prepare("INSERT INTO accounts(userId,username,password,balance) VALUES ('demo','demo','',50)").run();
 const readBalance=()=>db.prepare('SELECT userId,username,balance,cashback FROM accounts').first();
 const kv=await mf.getKVNamespace('SH7NA_KV');
 const env={DB:db,SH7NA_KV:kv},config={orderTimers:{inspection:90,payment:180,approval:75,deposit:65}};
 const catalog={sections:[{id:'landline_phone',title:'الخط الأرضي',flow:'two_step',items:[{id:'line',name:'فاتورة الخط الأرضي',price:null,active:true}]}]};
 await kv.put('ui_config',JSON.stringify(config));await kv.put('catalog',JSON.stringify(catalog));
 const call=(actor,action,body={},params=new URLSearchParams())=>orderRoute({env,actor,action,body,params,jsonResponse:(r,status)=>({r,status})});
 const admin=async(action,reqId,extra={})=>{const {r}=await call({isAdmin:true},action,{reqId,...extra});assert(r.ok,JSON.stringify(r));return r.order};
 const page=await browser.newPage({viewport:{width:390,height:844}});page.setDefaultTimeout(6200);
 const errors=[];page.on('pageerror',err=>{errors.push(err.message);console.error(err.message)});
 const html=readFileSync('../index.html','utf8');let offline=false;
 await page.route('**/*',async route=>{
  const req=route.request();if(req.isNavigationRequest())return route.fulfill({contentType:'text/html',body:html});
  const params=new URL(req.url()).searchParams,body=req.postDataJSON()||{},action=body.action||params.get('action');
  if(offline&&action==='order_status')return route.abort();
  let res=await call({userId:'demo'},action,body,params);
  if(!res)res={status:200,r:action==='catalog_get'?{ok:true,catalog}:{ok:true,account:await readBalance(),ledger:[],config,wallets:{vf_cash:'01000000001'}}};
  await route.fulfill({status:res.status,json:res.r,headers:{'Access-Control-Allow-Origin':'*'}});
 });
 await page.addInitScript(acc=>{sessionStorage.setItem('sh7_stage','browser-local-fixture');localStorage.setItem('sh7_staging_v12',JSON.stringify({currentUserId:acc.userId,accounts:{demo:acc},ledger:[]}))},account);
 await page.goto('https://demo.invalid/');
 const click=s=>page.locator(s).click();const wait=txt=>page.getByText(txt,{exact:true}).first().waitFor();
 async function start(){await click('.tile.digital');await page.getByText('الخط الأرضي',{exact:true}).click();await page.fill('#dv2-number','01234567890');await click('#dv2-body button');await wait('جاري فحص الفاتورة');return page.innerText('#order-ref')}
 const id=await start();const bill=await admin('order_set_amount',id,{amount:100});await wait('الفاتورة جاهزة');await click('#approve-price');await page.waitForFunction(()=>document.querySelector('#order-info').textContent.includes('51.00'));
 await page.screenshot({path:'../Bill-preview.png'});
 await click('#open-deposit');await page.locator('#net-deposit-input').waitFor();assert.equal(await page.inputValue('#net-deposit-input'),'51.00');await page.fill('#net-deposit-input','100');await click('#screen-deposit-amount button:last-child');await page.waitForTimeout(200);await click('#transfer-done-btn');await page.fill('#balance-sender-wallet','01000000000');await click('#deposit-submit');await wait('مراجعة الإيداع');const dep=await page.innerText('#order-ref');assert.equal((await readBalance()).balance,50);
 await admin('confirm_order',dep);await wait('تم الإيداع');assert.equal((await readBalance()).balance,150);await click('#return-bill');await wait('الفاتورة جاهزة');assert.equal(await page.innerText('#order-ref'),id);assert.equal(await page.evaluate(()=>tracked.order.expiresAtMs),bill.expiresAtMs);
 await click('#approve-price');await wait('بانتظار تأكيد الإدارة');assert.equal((await readBalance()).balance,150);await admin('order_confirm',id);await wait('تم الشحن بنجاح');assert.equal((await readBalance()).balance,49);console.log('PASS: browser → orderRoute → local D1/KV → browser, deposit + bill deadline + manual approval');
 await click('#leave-order');config.orderTimers.inspection=2;await kv.put('ui_config',JSON.stringify(config));const last=await start();offline=true;await page.waitForFunction(()=>document.querySelector('#order-info').textContent.includes('تعذّر'));assert.equal(await page.innerText('#order-time'),'00:00:00');offline=false;await page.evaluate(()=>window.dispatchEvent(new Event('online')));await wait('انتهت المهلة');assert.equal((await readBalance()).balance,49);assert.deepEqual(errors,[]);console.log('PASS: network failure at zero, reconnect and expiry, balance unchanged');
}finally{await browser.close();await mf.dispose()}
