const enc=new TextEncoder();
const hex=data=>Array.from(new Uint8Array(data),b=>b.toString(16).padStart(2,'0')).join('');
const digest=async text=>hex(await crypto.subtle.digest('SHA-256',enc.encode(text)));
async function mac(key,text){
 const k=await crypto.subtle.importKey('raw',enc.encode(key),{name:'HMAC',hash:'SHA-256'},false,['sign']);
 return hex(await crypto.subtle.sign('HMAC',k,enc.encode(text)));
}
async function derive(password,salt=crypto.randomUUID()){
 const key=await crypto.subtle.importKey('raw',enc.encode(password),'PBKDF2',false,['deriveBits']);
 const result=await crypto.subtle.deriveBits({name:'PBKDF2',salt:enc.encode(salt),iterations:100000,hash:'SHA-256'},key,256);
 return `v1:${salt}:${hex(result)}`;
}
async function sendMail(env,email,code,id){
 const at=Date.now();
 const signature=await mac(env.MAIL_SIGNING_KEY,[at,id,email,code].join('\n'));
 const init={method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({at,id,email,code,signature})};
 const response=env.MAILER?await env.MAILER.fetch('https://mailer.invalid/send',init):await fetch(env.MAIL_URL,init);
 return response.ok&&(await response.json()).ok===true;
}
export async function identify(db,req){
 const value=req.headers.get('X-Session-Id');if(!value)return null;
 const row=await db.prepare('SELECT userId FROM app_logins WHERE fingerprint=? AND untilMs>?').bind(await digest(value),Date.now()).first();return row?.userId||null;
}
export async function customerData(db,id){
 const account=await db.prepare('SELECT userId,username,displayName,balance,cashback,createdAt,updatedAt FROM accounts WHERE userId=?').bind(id).first();
 const rows=await db.prepare('SELECT data FROM ledger WHERE userId=? ORDER BY createdAt DESC LIMIT 100').bind(id).all();
 return {account,ledger:rows.results.map(r=>JSON.parse(r.data))};
}
export async function accounts(env,body,reply,req){
 const db=env.DB,action=body.action,email=String(body.username||'').trim().toLowerCase(),password=String(body.password||'');
 const fail=(error,status=400)=>reply({ok:false,error},status);
 const now=Date.now();
 if(action==='logout'){
  await db.prepare('DELETE FROM app_logins WHERE fingerprint=?').bind(await digest(req.headers.get('X-Session-Id')||'')).run();return reply({ok:true});
 }
 if(!['register_init','register_verify','login'].includes(action))return null;
 if(action==='register_init'){
  if(email.length>254||!/^[-a-z0-9_.+]+@[a-z0-9.-]+\.[a-z]{2,}$/i.test(email))return fail('اكتب بريدًا صحيحًا');
  if(!env.OTP_KEY||!env.MAIL_SIGNING_KEY||!(env.MAILER||env.MAIL_URL))return fail('خدمة البريد غير مُفعّلة في هذه البيئة',503);
  if(await db.prepare('SELECT userId FROM accounts WHERE lower(username)=?').bind(email).first())return fail('البريد مسجل بالفعل، استخدم تسجيل الدخول',409);
  const id=crypto.randomUUID();let number;do{number=crypto.getRandomValues(new Uint32Array(1))[0]}while(number>=4294800000);
  const code=String(100000+number%900000),proof=await mac(env.OTP_KEY,id+':'+code);
  const created=await db.prepare(`INSERT INTO mail_requests(id,email,issued,proof) SELECT ?,?,?,? WHERE (SELECT count(*) FROM mail_requests WHERE email=? AND issued>?)<3 AND NOT EXISTS(SELECT 1 FROM mail_requests WHERE email=? AND issued>?) RETURNING id`).bind(id,email,now,proof,email,now-86400000,email,now-60000).first();
  if(!created)return fail('انتظر دقيقة بين الطلبات. الحد 3 رسائل خلال 24 ساعة.',429);
  let sent=false;try{sent=await sendMail(env,email,code,id)}catch{}
  if(!sent){await db.prepare('DELETE FROM mail_requests WHERE id=?').bind(id).run();return fail('تعذّر إرسال الرسالة. أعد المحاولة لاحقًا.',503)}
  return reply({ok:true,challengeId:id,expiresAtMs:now+900000});
 }
 let uid;
 if(action==='register_verify'){
  const id=String(body.challengeId||''),code=String(body.code||'');
  if(!/^\d{6}$/.test(code))return fail('اكتب الرمز المكوّن من 6 أرقام');
  if(password.length<8||password.length>128||!/[a-z]/.test(password)||!/[A-Z]/.test(password)||!/[0-9]/.test(password)||!/[!-/:-@\[-`{-~]/.test(password))return fail('استخدم 8 إلى 128 خانة تشمل حرفًا إنجليزيًا كبيرًا وصغيرًا ورقمًا ورمزًا');
  const fingerprint=await mac(env.OTP_KEY,id+':'+code);
  const record=await db.prepare(`UPDATE mail_requests SET attempts=attempts+1,used=CASE WHEN proof=? THEN 1 ELSE 0 END WHERE id=? AND used=0 AND attempts<5 AND issued>? RETURNING email,used`).bind(fingerprint,id,now-900000).first();
  if(!record?.used)return fail('الرمز غير صحيح أو لم يعد صالحًا');
  uid='ID-'+crypto.randomUUID();const iso=new Date(now).toISOString();
  const inserted=await db.prepare(`INSERT INTO accounts(userId,username,displayName,password,balance,cashback,createdAt,updatedAt) VALUES (?,?,?,?,0,0,?,?) ON CONFLICT DO NOTHING RETURNING userId`).bind(uid,record.email,record.email.split('@')[0],await derive(password),iso,iso).first();
  if(!inserted)return fail('تعذّر إنشاء الحساب، جرّب تسجيل الدخول',409);
 }else{
  const row=await db.prepare('SELECT userId,password FROM accounts WHERE lower(username)=?').bind(email).first();
  if(!row?.password.startsWith('v1:')||password.length>128||await derive(password,row.password.split(':')[1])!==row.password)return fail('راجع بيانات الدخول أو تواصل مع الدعم',401);
  uid=row.userId;
 }
 const sessionId=crypto.randomUUID()+crypto.randomUUID();
 await db.prepare('INSERT INTO app_logins(userId,fingerprint,untilMs) VALUES(?,?,?) ON CONFLICT(userId) DO UPDATE SET fingerprint=excluded.fingerprint,untilMs=excluded.untilMs').bind(uid,await digest(sessionId),Date.now()+86400000).run();
 return reply({ok:true,sessionId,...await customerData(db,uid)});
}
