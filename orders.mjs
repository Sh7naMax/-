import {collectFields} from './catalog.mjs';
import {queries,startStage,transition,expireDue} from './clock.mjs';
export {expireDue};
export const defaultTimes={deposit:900,inspection:900,payment:900,direct:900,approval:900};
export function validateTimers(t={}){
 const times={...defaultTimes};
 for(const key in times){const n=t[key]??900;if(!Number.isInteger(n)||n<1||n>86400)throw Error('BAD_TIMER');times[key]=n}
 return times;
}
function cents(x){
 if(!['number','string'].includes(typeof x)||!/^\d{1,8}(\.\d{1,2})?$/.test(String(x))||Number(x)<=0)throw Error('BAD_AMOUNT');
 return Math.round(Number(x)*100);
}
function share(amount,rate){
 if(typeof rate!=='number'||!Number.isFinite(rate)||rate<0||rate>1)throw Error('BAD_RATE');
 return Math.round(amount*Math.round(rate*1e6)/1e6);
}
function quote(value,rate){const a=cents(value),f=share(a,rate);return {amount:a/100,fee:f/100,total:(a+f)/100}}
async function account(db,id){
 const a=await db.prepare('SELECT userId,username,balance,cashback FROM accounts WHERE userId=?').bind(id).first();
 if(!a)throw Error('ACCOUNT_NOT_FOUND');return a;
}
async function load(db,id){
 await db.prepare(queries.expire).bind(id).run();
 const row=await db.prepare('SELECT data FROM orders WHERE reqId=?').bind(id).first();
 const o=row&&JSON.parse(row.data);if(!o||o.clockVersion!==1)throw Error('ORDER_NOT_FOUND');return o;
}
async function active(db,uid,type){const r=await db.prepare(queries.active).bind(uid,type).first();return r?JSON.parse(r.data):null}
async function create(db,who,b,catalog,r,t){
 const deposit=b.action==='deposit_request',type=deposit?'deposit':'service';
 const acc=await account(db,who);
 const current=await active(db,who,type);if(current)return {ok:false,code:'ACTIVE_OP',active:current};
 const ms=Date.now(),stamp=new Date(ms).toISOString();
 const reqId=deposit&&b.reqId?String(b.reqId):(deposit?'DEP-':'ORD-')+crypto.randomUUID();
 if(!/^[A-Za-z0-9_-]{4,96}$/.test(reqId))throw Error('BAD_REFERENCE');
 const o={reqId,id:reqId,userId:who,username:acc.username,type,action:b.action,createdAt:stamp,updatedAt:stamp,replyText:'بانتظار التأكيد'};
 if(deposit){
  const n=cents(b.net);if(n<cents(r.minDepositAmount??5)||n>cents(r.maxDepositAmount??10000))throw Error('BAD_AMOUNT');
  if(!/^01[0125]\d{8}$/.test(String(b.wallet))||!b.method)throw Error('BAD_WALLET');
  const price=quote(b.net,r.depositFeeRate??0.02);
  Object.assign(o,price,{net:n/100,paid:price.total,cashback:share(n,r.cashbackRate??0.0025)/100,wallet:String(b.wallet),method:String(b.method),status:'pending'});
 }else{
  const s=catalog.sections.find(x=>x.id===b.section&&x.active!==false);
  const item=s?.items?.find(x=>x.id===b.itemId&&x.active!==false);
  if(!item||!['one_step','two_step'].includes(s.flow))throw Error('BAD_SERVICE');
  const pkg=item.packages?.find(x=>x.id===b.packageId&&x.active!==false);
  if((item.packages?.length||b.packageId)&&!pkg)throw Error('BAD_PACKAGE');
  const {number,details}=collectFields(item,b);
  if(b.expectedFlow && b.expectedFlow!==s.flow)throw Error('BAD_QUOTE');
  const name=item.name+(pkg?' — '+pkg.name:'');const topup=item.feeKind==='topup';
  Object.assign(o,{flow:s.flow,section:s.id,itemId:item.id,packageId:pkg?.id||'',productName:name,feeKind:topup?'topup':'product',meta:{number,details,productName:name,section:s.id,itemId:item.id,packageId:pkg?.id||''}});
  if(s.flow==='two_step')Object.assign(o,{status:'checking',replyText:'جاري الفحص'});
  else{
   const v=pkg?pkg.price:(item.price??b.amount);
   Object.assign(o,quote(v,topup?r.carrierTopupFeeRate??0.15:r.orderShippingFeeRate??0.01),{status:'awaiting_admin'});
   if(b.expectedTotal!==undefined && b.expectedTotal!==o.total)throw Error('BAD_QUOTE');
   if(acc.balance<o.total)throw Error('INSUFFICIENT');
  }
 }
 const order=startStage(o,t,ms);
 const line={...order,reference:reqId,source:deposit?'balance':'order',sign:deposit?'+':'-',amount:deposit?o.net:o.total??0,net:o.amount??0,paid:o.total??0,cashback:o.cashback??0};
 await db.batch([
  db.prepare('INSERT INTO orders(reqId,userId,type,status,data,createdAt,updatedAt) VALUES(?,?,?,?,?,?,?)').bind(reqId,who,type,o.status,JSON.stringify(order),stamp,stamp),
  db.prepare('INSERT INTO ledger(reqId,userId,data,createdAt) VALUES(?,?,?,?)').bind(reqId,who,JSON.stringify(line),stamp)
 ]);
 return {ok:true,reqId,status:o.status,order};
}
// Internal entry point. actor comes from the parent Worker's verified identity, never request JSON.
export async function handleOrder(db,actor,b,{catalog={sections:[]},rates={},timers={}}={}){
 const who=actor?.userId,admin=actor?.isAdmin===true;
 const fail=(code,extra={})=>({ok:false,code,error:({BAD_QUOTE:'اتغير السعر أو نوع الطلب. افتح الخدمات مرة تانية وراجع الإجمالي.',BAD_FIELD:'راجع بيانات الخدمة المطلوبة',BAD_SERVICE:'الخدمة غير متاحة حاليًا',BAD_PACKAGE:'الباقة غير متاحة حاليًا',INSUFFICIENT:'اشحن الرصيد أولاً',EXPIRED:'انتهت المهلة، أعد المحاولة',ACTIVE_OP:'عندك عملية جارية من نفس النوع',STATE_CHANGED:'تم تحديث الطلب، أعد تحميله',BAD_AMOUNT:'راجع المبلغ',REUSED_REFERENCE:'رقم العملية مستخدم بالفعل'})[code]||'تعذر تنفيذ الطلب',...extra});
 try{
  const t=validateTimers(timers),a=b.action;
  if(a==='deposit_request'||a==='order_create'){
   if(!who)return fail('ACCOUNT_REQUIRED');
   const res=await create(db,who,b,catalog,rates,t);return res.ok?res:fail(res.code,{active:res.active});
  }
  if(a==='active_orders'){
   if(!who)return fail('ACCOUNT_REQUIRED');
   return {ok:true,deposit:await active(db,who,'deposit'),service:await active(db,who,'service')};
  }
  if(!admin&&!who)return fail('ACCOUNT_REQUIRED');
  const o=await load(db,String(b.reqId||''));
  if(!admin&&who!==o.userId)return fail('ORDER_NOT_FOUND');
  if(a==='order_status')return {ok:true,order:o};
  if(o.status==='expired')return fail('EXPIRED',{order:o});
  if(['confirmed','rejected'].includes(o.status))return fail('STATE_CHANGED',{order:o});
  let next,price;
  if(a==='order_pay'){
   if(who!==o.userId||o.status!=='ready')return fail('STATE_CHANGED');
   const acc=await account(db,who);if(acc.balance<o.total)return fail('INSUFFICIENT',{missing:Math.round((o.total-acc.balance)*100)/100});
   next='awaiting_admin';
  }else{
   if(!admin)return fail('ADMIN_REQUIRED');
   if(a==='order_set_amount'&&o.status==='checking'){
    next='ready';price=quote(b.amount,o.feeKind==='topup'?rates.carrierTopupFeeRate??0.15:rates.orderShippingFeeRate??0.01);
   }else if(['confirm_order','order_confirm'].includes(a)&&['pending','awaiting_admin'].includes(o.status)){
    if(o.type==='deposit'&&[b.amount,b.net].some(x=>x!=null&&cents(x)!==cents(o.net)))return fail('AMOUNT_CHANGED');
    next='confirmed';
   }else if(['reject_order','order_reject'].includes(a))next='rejected';
   else return fail('STATE_CHANGED');
  }
  const order=await transition(db,o,next,t,price,String(b.replyText||'').slice(0,300));
  return {ok:true,order,status:order.status,reqId:order.reqId};
 }catch(e){
  const msg=String(e.message);if(/CHECK_BALANCE_OR_AMOUNT|INSUFFICIENT/.test(msg))return fail('INSUFFICIENT');
  if(/UNIQUE constraint failed/.test(msg))return fail('REUSED_REFERENCE');
  if(/ACTIVE_OP/.test(msg))return fail('ACTIVE_OP');
  if(/RELOAD_ORDER|DEADLINE|BAD_TRANSITION/.test(msg))return fail('STATE_CHANGED');
  if(/^(BAD_\w+|ORDER_NOT_FOUND|ACCOUNT_NOT_FOUND)$/.test(msg))return fail(msg);
  throw e;
 }
}
