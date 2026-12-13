import {createRequire} from 'node:module';
import {Miniflare} from 'miniflare';
import {randomUUID,createHmac} from 'node:crypto';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';
const {chromium}=createRequire(import.meta.url)('playwright');
const testAdmin=randomUUID();
const mail=[],signing=randomUUID();
// Local emulation: Apps Script code runs against a memory-only mailbox; no external requests.
const sandbox={ContentService:{MimeType:{JSON:'json'},createTextOutput:value=>({setMimeType:()=>value})},PropertiesService:{getScriptProperties:()=>({getProperty:()=>signing})},Utilities:{computeHmacSha256Signature:(msg,key)=>Array.from(createHmac('sha256',key).update(msg).digest())},LockService:{getScriptLock:()=>({waitLock(){},releaseLock(){}})},CacheService:{getScriptCache:()=>({get(){},put(){}})},MailApp:{getRemainingDailyQuota:()=>10,sendEmail:m=>mail.push(m)}};
vm.runInNewContext(readFileSync('../Email-Service/Code.gs','utf8'),sandbox);
const mf=new Miniflare({modules:true,compatibilityDate:'2025-02-01',scriptPath:'worker.mjs',kvNamespaces:['SH7NA_KV'],d1Databases:['DB'],bindings:{ADMIN_KEY:testAdmin,STAGE:'test',OTP_KEY:randomUUID(),MAIL_SIGNING_KEY:signing,WEB_ORIGIN:'https://demo.invalid'},serviceBindings:{MAILER:async req=>new Response(sandbox.doPost({postData:{contents:await req.text()}}))}});
const browser=await chromium.launch({args:['--no-sandbox']});
try{
 const db=await mf.getD1Database('DB');
 for(const f of ['schema-test.sql','migration.sql','accounts.sql']){
  const sql=readFileSync(f,'utf8').replace(/^--.*$/gm,'').trim().replace(/\n\s+/g,' ').replace(/\nEND;/g,' END;');
  for(const stmt of sql.split(/;\s*(?=CREATE )/))await db.prepare(stmt).run();
 }
 const page=await browser.newPage({viewport:{width:390,height:844}});page.setDefaultTimeout(5000);
 const errors=[];page.on('pageerror',e=>{errors.push(e.message);console.error(e.message)});
 const html=readFileSync('../index.html','utf8');
 await page.route('**/*',async route=>{
  const req=route.request();if(req.isNavigationRequest())return route.fulfill({contentType:'text/html',body:html});
  if(!req.url().startsWith('https://staging.invalid/'))return route.abort();
  const resp=await mf.dispatchFetch(req.url(),{method:req.method(),body:req.postData()||undefined,headers:req.headers()});
  const text=await resp.text();if(resp.status>=400)console.log('HTTP',resp.status,text.slice(0,120));
  await route.fulfill({status:resp.status,body:text,headers:{'Access-Control-Allow-Origin':'https://demo.invalid','Access-Control-Allow-Headers':'Content-Type,X-Session-Id','Content-Type':'application/json'}})
 });
 await page.goto('https://demo.invalid/');await page.click('.profile');
 const address='example@example.invalid',pwd='Example!'+randomUUID();
 await page.fill('#reg-username',address);await page.click('#request-code');await page.locator('#signup-next').waitFor();assert.equal(mail.length,1);assert.equal(mail[0].to,address);
 assert.equal((await db.prepare('SELECT count(*) AS n FROM accounts').first()).n,0);
 await page.screenshot({path:'../Signup-preview.png'});
 await page.fill('#reg-code',mail[0].body.match(/\b\d{6}\b/)[0]);await page.fill('#reg-password',pwd);await page.fill('#reg-repeat',pwd);await page.click('#complete-reg');await page.locator('#account-wallet-box').waitFor();
 assert.equal((await db.prepare('SELECT count(*) AS n FROM accounts').first()).n,1);
 await page.click('#account-wallet-box button[onclick="logoutAccount()"]');await page.fill('#login-username',address);await page.fill('#login-password',pwd);await page.click('#enter-account');await page.locator('#account-wallet-box').waitFor();
 await page.click('.brand');await page.click('.tile.digital');await page.getByText('الخط الأرضي',{exact:true}).click();await page.fill('#dv2-number','01234567890');await page.click('#dv2-body button');await page.getByText('جاري فحص الفاتورة',{exact:true}).waitFor();assert.deepEqual(errors,[]);
 console.log('PASS: Chromium + Worker + local D1/KV + simulated MailApp: mail, no account before verification, signup, logout, login, timed service request');
 const api=async body=>{const resp=await mf.dispatchFetch('https://staging.invalid/',{method:'POST',headers:{'Content-Type':'application/json','X-Admin-Key':testAdmin},body:JSON.stringify(body)});return resp.json()};
 const previous=await db.prepare('SELECT reqId FROM orders LIMIT 1').first();assert((await api({action:'order_reject',reqId:previous.reqId})).ok);
 const {userId}=await db.prepare('SELECT userId FROM accounts').first();
 const operation=(action,fields)=>api({action,userId,...fields});
 const balance=async()=>db.prepare('SELECT balance,cashback FROM accounts').first();
 assert((await operation('adjust_balance',{delta:110})).ok);
 assert((await operation('adjust_balance',{delta:-15})).ok);
 assert((await operation('cashback_adjust',{mode:'add',amount:7.50})).ok);
 assert((await operation('cashback_adjust',{mode:'deduct',amount:2.50})).ok);
 assert.equal((await operation('cashback_transfer',{amount:6})).ok,false);
 assert((await operation('cashback_transfer',{amount:2.25})).ok);
 assert.deepEqual(await balance(),{balance:97.25,cashback:2.75});
 assert((await operation('cashback_transfer',{all:true})).ok);
 assert((await operation('cashback_adjust',{mode:'add',amount:3})).ok);
 assert((await operation('cashback_adjust',{mode:'set',amount:0})).ok);
 assert.deepEqual(await balance(),{balance:100,cashback:0});
 assert.equal((await db.prepare("SELECT count(*) AS n FROM ledger WHERE json_extract(data,'$.source')='admin'").first()).n,8);
 console.log('PASS: manual balance and cashback, partial/full transfers, overdraw rejected, eight ledger records');
 const catalog={sections:[{id:'games_1',title:'شحن الألعاب',flow:'one_step',items:[{id:'x',name:'نجوم السماء',description:'اكتب معرّف اللاعب ورقم السيرفر لاستلام الباقة.',feeKind:'product',fields:[{id:'player',kind:'text',label:'معرّف اللاعب',required:true},{id:'world',kind:'digits',label:'رقم السيرفر',required:true}],packages:[{id:'off',name:'باقة مخفية',price:40,active:false},{id:'large',name:'باقة 500 نجمة',price:50}]}]},{id:'hidden',title:'قسم غير منشور',active:false,flow:'two_step',items:[{id:'hidden1',name:'خدمة خاصة'}]},{id:'mobile',title:'شحن الموبايل',flow:'one_step',items:[{id:'flex',name:'رصيد مفتوح',price:null,feeKind:'topup',fields:[{id:'mob',label:'رقم الموبايل',kind:'phone',required:true}]}]}]};
 const publish=async()=>assert((await api({action:'catalog_set',catalog})).ok);
 await publish();await page.click('#leave-order');await page.click('.tile.digital');await page.getByText('شحن الألعاب',{exact:true}).waitFor();assert.equal(await page.getByText('قسم غير منشور',{exact:true}).count(),0);
 await page.fill('.catalog-list input[type=search]','نجمة');assert.equal(await page.locator('.catalog-card').count(),1);
 await page.click('.catalog-card');assert.equal(await page.getByText('باقة مخفية',{exact:true}).count(),0);await page.getByText('باقة 500 نجمة',{exact:true}).click();
 assert.equal(await page.innerText('#catalog-total'),'الإجمالي: 50.50 جنيه');await page.fill('#dv2-number','Nova-101');await page.fill('#dv2-field-1','405');await page.screenshot({path:'../Catalog-preview.png'});
 catalog.sections[0].items[0].packages[1].price=60;await publish();await page.click('.cat-form button');await page.getByText(/اتغير السعر/).waitFor();assert.equal((await db.prepare('SELECT count(*) AS n FROM orders').first()).n,1);
 await page.click('#dv2-back');await page.click('#dv2-back');await page.click('#dv2-back');await page.click('.tile.digital');await page.getByText('شحن الألعاب',{exact:true}).click();await page.getByText('باقة 500 نجمة',{exact:true}).click();await page.fill('#dv2-number','Nova-101');await page.fill('#dv2-field-1','405');await page.click('.cat-form button');await page.getByText('بانتظار تأكيد الإدارة',{exact:true}).waitFor();
 const row=await db.prepare("SELECT data FROM orders WHERE status='awaiting_admin'").first();const saved=JSON.parse(row.data);assert.equal(saved.total,60.60);assert.equal(saved.meta.details['2. رقم السيرفر'],'405');assert.equal((await db.prepare('SELECT balance FROM accounts').first()).balance,100);
 assert((await api({action:'order_confirm',reqId:saved.reqId})).ok);await page.getByText('تم الشحن بنجاح',{exact:true}).waitFor();assert.equal((await db.prepare('SELECT balance FROM accounts').first()).balance,39.4);
 await page.click('#leave-order');await page.click('.tile.digital');await page.getByText('شحن الموبايل',{exact:true}).click();await page.fill('#dv2-number','01000000000');await page.fill('#dv2-amount','20');assert.equal(await page.innerText('#catalog-total'),'الإجمالي: 23.00 جنيه');await page.click('.cat-form button');await page.getByText('بانتظار تأكيد الإدارة',{exact:true}).waitFor();assert.equal(JSON.parse((await db.prepare("SELECT data FROM orders WHERE status='awaiting_admin'").first()).data).total,23);
 assert.deepEqual(errors,[]);console.log('PASS: catalog publishing, hiding, search, custom fields, stale price blocked, package total, admin confirmation, variable topup amount');
}finally{await browser.close();await mf.dispose()}
