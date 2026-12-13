import sqlite3,subprocess,json,time
q=json.loads(subprocess.check_output(['node','--input-type=module','-e',"import {queries,startStage} from './clock.mjs';import assert from 'node:assert/strict';assert.equal(startStage({status:'ready'},{payment:30},0).expiresAtMs,30000);assert.equal(startStage({status:'pending'},{},0).expiresAtMs,900000);console.log(JSON.stringify(queries))"]))
d=sqlite3.connect(':memory:');s=d.execute
for file in ['schema-test.sql','migration.sql','migration.sql']:d.executescript(open(file).read())
s("insert into accounts(userId,username,password,balance) values('u','demo','',50)")
future=int(time.time()*1000)+900000
def add(i,t,st,deadline=future):
 o=dict(reqId=i,userId='u',type=t,status=st,net=100 if t=='deposit' else None,total=101,cashback=.25 if t=='deposit' else 0,clockVersion=1,expiresAtMs=deadline)
 s('insert into orders values(?,?,?,?,?,null,null)',(i,'u',t,st,json.dumps(o)));s("insert into ledger values(?,'u','{}',null)",(i,));return o
def change(o,st):
 return s(q['transition'],(st,json.dumps(dict(o,status=st)),'now',o['reqId'],o['status'],o['expiresAtMs'])).fetchone()
def bal():return s('select balance,cashback from accounts').fetchone()
a=add('1','service','ready');b=add('2','deposit','pending');assert all(s(q['active'],('u',t)).fetchone() for t in ['service','deposit']);assert not change(a,'awaiting_admin');assert bal()==(50,0)
assert change(b,'confirmed') and not change(b,'confirmed');assert bal()==(150,.25)
assert change(a,'awaiting_admin');assert bal()==(150,.25);a['status']='awaiting_admin';assert change(a,'confirmed') and not change(a,'confirmed');assert bal()==(49,.25)
for i,(t,st) in enumerate([('deposit','pending'),('service','awaiting_admin'),('service','checking'),('service','ready')],10):
 o=add(str(i),t,st,1);assert not change(o,'confirmed') and not change(o,'rejected');assert s(q['due']).fetchone();s(q['expire'],(str(i),));assert s("select json_extract(data,'$.status') from ledger where reqId=?",(str(i),)).fetchone()==('expired',)
assert change(add('3','deposit','pending'),'rejected');assert bal()==(49,.25)
c=add('4','service','awaiting_admin')
try:change(c,'confirmed');raise AssertionError()
except sqlite3.IntegrityError as e:assert 'CHECK_BALANCE' in str(e)
assert s("select status from orders where reqId='4'").fetchone()==('awaiting_admin',)
e=add('5','deposit','pending');s("delete from ledger where reqId='5'")
try:change(e,'confirmed');raise AssertionError()
except sqlite3.IntegrityError as err:assert 'MISSING_LEDGER' in str(err)
assert bal()==(49,.25);print('PASS: SQLite',sqlite3.sqlite_version,'+ clock defaults and custom duration')
