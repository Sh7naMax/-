// Google Apps Script. Configure MAIL_SIGNING_KEY under Script Properties, not in the file.
function doPost(e) {
  const result = ok => ContentService.createTextOutput(JSON.stringify({ok})).setMimeType(ContentService.MimeType.JSON);
  try {
    const {at,id,email,code,signature}=JSON.parse(e.postData.contents);
    const key=PropertiesService.getScriptProperties().getProperty('MAIL_SIGNING_KEY');
    if(!key || !Number.isFinite(at) || Math.abs(Date.now()-at)>120000 || !/^[a-f0-9-]{36}$/.test(id) || !/^\d{6}$/.test(code) || !/^[-a-z0-9_.+]+@[a-z0-9.-]+\.[a-z]{2,}$/i.test(email))return result(false);
    const expected=Utilities.computeHmacSha256Signature([at,id,email,code].join('\n'),key).map(b=>(b&255).toString(16).padStart(2,'0')).join('');
    if(expected!==signature)return result(false);
    const lock=LockService.getScriptLock();lock.waitLock(5000);
    try {
      const cache=CacheService.getScriptCache();if(cache.get(id))return result(true);
      if(MailApp.getRemainingDailyQuota()<1)return result(false);
      MailApp.sendEmail({to:email,subject:'Sh7naMax | تأكيد بريدك الإلكتروني',name:'Sh7naMax',body:'رمز تأكيد التسجيل في Sh7naMax: '+code+'\nصالح لمدة 15 دقيقة من وقت الطلب. لا تشارك الرمز مع أي شخص.\nإذا لم تطلب التسجيل تجاهل الرسالة.'});
      cache.put(id,'sent',300);return result(true);
    } finally {lock.releaseLock()}
  }catch(err){return result(false)}
}
