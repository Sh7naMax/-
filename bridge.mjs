import {handleOrder,expireDue,validateTimers} from './orders.mjs';
// Use inside the parent worker only. Pass verified actor and the parent's JSON response helper.
const supported=new Set(['deposit_request','order_create','order_pay','order_status','active_orders','order_set_amount','order_confirm','order_reject','confirm_order','reject_order']);
export async function orderRoute({env,action,body,params,actor,catalogDefault,jsonResponse}){
 if(!supported.has(action))return null;
 const kv=env.SH7NA_KV;
 if(!kv)return jsonResponse({ok:false,error:'إعدادات المتجر غير متصلة'},503);
 const config=await kv.get('ui_config','json')||{};
 const catalog=action==='order_create'?(await kv.get('catalog','json')||catalogDefault):undefined;
 if(action==='order_create'&&!Array.isArray(catalog?.sections))return jsonResponse({ok:false,error:'الكتالوج غير متاح'},503);
 const result=await handleOrder(env.DB,actor,{...body,action,reqId:body.reqId||params.get('reqId')},{catalog,timers:config.orderTimers,rates:config.rates});
 return jsonResponse({...result,serverNowMs:Date.now()},result.ok?200:409);
}
export {expireDue,validateTimers};
