// Staging adapter for the existing Android wallet actions. Called only after admin approval.
import {customerData} from './accounts.mjs';
export const walletActions = new Set(['adjust_balance','cashback_transfer','cashback_adjust']);
function minor(n){
 if (!['number','string'].includes(typeof n)||!/^[-]?\d{1,8}(\.\d{1,2})?$/.test(String(n)))return NaN;
 return Math.round(Number(n)*100);
}
export async function walletDecision(db,b,reply){
 const fail=error=>reply({ok:false,error},409);
 const userId=String(b.userId||'').trim();
 const a=await db.prepare('SELECT username,balance,cashback FROM accounts WHERE userId=?').bind(userId).first();
 if(!a)return fail('العميل غير موجود');
 const oldBalance=minor(a.balance),oldCashback=minor(a.cashback);
 let balance=oldBalance,cb=oldCashback;
 const v=minor(b.amount);let type=b.action;let label;
 if(type==='adjust_balance'){
  balance=b.balance!=null?minor(b.balance):balance+minor(b.delta??b.amount);
  type=balance>=oldBalance?'deposit':'service';label='تعديل رصيد من الإدارة';
 }else if(type==='cashback_transfer'){
  const transfer=b.all===true?cb:v;
  if(!(transfer>0&&transfer<=cb))return fail('راجع الكاش باك المتاح');
  balance+=transfer;cb-=transfer;label='نقل كاش باك للرصيد';
 }else if(type==='cashback_adjust'){
  if(b.mode==='set')cb=v;
  else if(v>0&&['add','deduct'].includes(b.mode))cb+=b.mode==='add'?v:-v;
  else return fail('راجع مبلغ الكاش باك');
  label='تعديل الكاش باك';
 }else return fail('عملية غير معروفة');
 if(![balance,cb].every(n=>Number.isSafeInteger(n)&&n>=0&&n<=9999999999))return fail('راجع المبلغ والرصيد المتاح');
 if(balance===oldBalance&&cb===oldCashback)return fail('لم يتغير الرصيد');
 const delta=(balance-oldBalance)/100,deltaCb=(cb-oldCashback)/100;
 const now=new Date(),stamp=now.toISOString(),reqId='ADJ-'+crypto.randomUUID();
 const entry={reqId,userId,username:a.username,source:'admin',type,status:'confirmed',sign:(delta||deltaCb)<0?'-':'+',amount:Math.abs(delta||deltaCb),balanceDelta:delta,cashbackDelta:deltaCb,balanceAfter:balance/100,cashbackAfter:cb/100,replyText:String(b.note||'').trim().slice(0,240)||label,time:now.toLocaleTimeString('ar-EG',{timeZone:'Africa/Cairo',hour:'2-digit',minute:'2-digit'}),createdAt:stamp};
 // Compare with the original snapshot inside the batch: competing edits cannot overwrite each other.
 const results=await db.batch([
  db.prepare('INSERT INTO ledger(reqId,userId,data,createdAt) SELECT ?,userId,?,? FROM accounts WHERE userId=? AND balance=? AND cashback=?').bind(reqId,JSON.stringify(entry),stamp,userId,a.balance,a.cashback),
  db.prepare('UPDATE accounts SET balance=?,cashback=?,updatedAt=? WHERE userId=? AND EXISTS (SELECT 1 FROM ledger WHERE reqId=? AND userId=?)').bind(balance/100,cb/100,stamp,userId,reqId,userId)
 ]);
 if(results[1].meta.changes!==1)return fail('تم تحديث الحساب، راجع القيم قبل تأكيد جديد');
 return reply({ok:true,reqId,...await customerData(db,userId)});
}
