// Digital services only. Old items without a field list keep a single number input.
const text=(v,max=90)=>typeof v==='string'&&!!v.trim()&&v.length<=max;
const money=v=>typeof v==='number'&&v>0&&/^\d{1,8}(\.\d{1,2})?$/.test(String(v));
const list=(xs,limit)=>Array.isArray(xs)&&xs.length<=limit&&xs.every(x=>x&&text(x.id)&&/^[a-zA-Z0-9_-]+$/.test(x.id)&&(x.active===undefined||typeof x.active==='boolean')&&(!x.image||(/^https:\/\//i.test(x.image)&&text(x.image,1500))))&&new Set(xs.map(x=>x.id)).size===xs.length;
export function validateCatalog(cat){
 if(!list(cat?.sections,100))return 'راجع الأقسام ومعرفاتها وروابط الصور';
 for(const s of cat.sections){
  if(!text(s.title)||!['one_step','two_step'].includes(s.flow)||!list(s.items,100))return 'راجع عنوان القسم ونوعه والخدمات المضافة';
  for(const it of s.items){
   if(!text(it.name)||!['topup','product'].includes(it.feeKind||'product')||(it.description&&!text(it.description,240)))return 'راجع اسم الخدمة ووصفها ونوع الرسوم';
   if(it.fields&&(!list(it.fields,6)||!it.fields.length||it.fields.some(f=>!text(f.label,48)||!['phone','digits','text','email'].includes(f.kind)||typeof f.required!=='boolean')||!it.fields[0].required))return 'راجع حقول '+it.name+'، أول حقل مطلوب';
   const packs=it.packages||[];
   if(!list(packs,100)||packs.some(p=>!text(p.name)||!money(p.price)))return 'راجع أسماء وأسعار باقات '+it.name;
   if(s.flow==='one_step'&&!packs.length&&it.price!=null&&!money(it.price))return 'السعر غير صحيح لخدمة '+it.name;
  }
 }
 return '';
}
export function collectFields(item,body){
 if(!item.fields?.length){const number=String(body.number||'').trim();if(!number||number.length>120)throw Error('BAD_NUMBER');return {number}}
 const details={};
 for(const [i,f] of item.fields.entries()){
  const v=String(body.fields?.[f.id]??'').trim();
  if(!v&&!f.required)continue;
  if(!v||v.length>120||(f.kind==='digits'&&!/^\d+$/.test(v))||(f.kind==='phone'&&!/^\d{8,15}$/.test(v))||(f.kind==='email'&&!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v)))throw Error('BAD_FIELD');
  details[`${i+1}. ${f.label}`]=v;
 }
 return {number:body.fields[item.fields[0].id].trim(),details};
}
