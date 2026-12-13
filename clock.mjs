// Internal helpers, not public HTTP handlers. Use only server-built, validated orders.
const stages={pending:'deposit',checking:'inspection',ready:'payment',awaiting_admin:'approval'};
export function startStage(order,settings={},ms=Date.now()) {
 const key=order.status==='awaiting_admin' && order.flow==='one_step'?'direct':stages[order.status];
 if(!key) throw Error('INVALID_STAGE');
 const seconds=settings[key]??900;
 if(!Number.isSafeInteger(seconds)||seconds<1||seconds>86400) throw Error('INVALID_DURATION');
 return {...order,clockVersion:1,stageStartedAtMs:ms,expiresAtMs:ms+seconds*1000};
}
const now=`(CAST(strftime('%s','now') AS INTEGER)*1000+CAST(substr(strftime('%f','now'),4,3) AS INTEGER))`;
const deadline=`json_extract(data,'$.expiresAtMs')`;
const live=`json_extract(data,'$.clockVersion')=1 AND status IN ('ready','checking','pending','awaiting_admin')`;
export const queries={
 active:`SELECT data FROM orders WHERE userId=? AND type=? AND ${live} AND ${deadline}>${now} LIMIT 1`,
 expire:`UPDATE orders SET status='expired',updatedAt=strftime('%Y-%m-%dT%H:%M:%fZ','now'),data=json_set(data,'$.status','expired','$.replyText','انتهت المهلة، أعد المحاولة','$.updatedAt',strftime('%Y-%m-%dT%H:%M:%fZ','now')) WHERE ${live} AND ${deadline}<=${now} AND reqId=?`,
 due:`SELECT reqId FROM orders WHERE ${live} AND ${deadline}<=${now} LIMIT 40`,
 transition:`UPDATE orders SET status=?1,data=?2,updatedAt=?3 WHERE reqId=?4 AND status=?5 AND ${live} AND ${deadline}>${now} AND ${deadline}=?6 AND (?1!='awaiting_admin' OR EXISTS(SELECT 1 FROM accounts a WHERE a.userId=orders.userId AND a.balance>=json_extract(orders.data,'$.total'))) RETURNING data`
};
export async function expireDue(db){const {results}=await db.prepare(queries.due).all();for(const row of results)await db.prepare(queries.expire).bind(row.reqId).run()}
// Pass an order freshly read from D1, never a client object. No separate balance writes!
export async function transition(db,old,next,settings={},quote=null,reason=''){
 const ms=Date.now(),updatedAt=new Date(ms).toISOString();
 let o={...old,status:next,updatedAt};
 if(next==='ready'){
  if(!quote||![quote.amount,quote.fee].every(Number.isFinite)||quote.amount<0.01||quote.fee<0) throw Error('BAD_QUOTE');
  o.amount=+quote.amount.toFixed(2);o.fee=+quote.fee.toFixed(2);o.total=+(o.amount+o.fee).toFixed(2);o.readyAt=updatedAt;
 }
 if(next==='ready'||next==='awaiting_admin')o=startStage(o,settings,ms);
 else if(!['confirmed','rejected'].includes(next))throw Error('INVALID_DECISION');
 o.replyText=({ready:'المبلغ جاهز',awaiting_admin:'بانتظار التأكيد',confirmed:'تم التأكيد',rejected:reason||'تم رفض الطلب'})[next];
 const row=await db.prepare(queries.transition).bind(next,JSON.stringify(o),updatedAt,old.reqId,old.status,old.expiresAtMs).first();
 if(row)return JSON.parse(row.data);
 await db.prepare(queries.expire).bind(old.reqId).run();
 throw Error('RELOAD_ORDER_AND_BALANCE');
}
