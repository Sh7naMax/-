-- Staging only. Activate only with the new Worker for newly created orders.
CREATE INDEX IF NOT EXISTS sh7_user_status ON orders(userId,status,createdAt);
CREATE INDEX IF NOT EXISTS sh7_ledger_time ON ledger(userId,createdAt);
CREATE INDEX IF NOT EXISTS sh7_status ON orders(status,createdAt);
-- Guard the transition and apply the monetary movement in the SAME statement.
CREATE TRIGGER IF NOT EXISTS sh7_guard_v1 BEFORE UPDATE ON orders
WHEN json_extract(OLD.data,'$.clockVersion')=1
BEGIN
 SELECT CASE WHEN OLD.status NOT IN ('checking','pending','ready','awaiting_admin')
 OR NEW.reqId IS NOT OLD.reqId OR NEW.userId IS NOT OLD.userId OR NEW.type IS NOT OLD.type
 OR json_extract(NEW.data,'$.clockVersion') IS NOT 1 OR json_extract(NEW.data,'$.status') IS NOT NEW.status
 OR NEW.status IS NULL OR NEW.status NOT IN ('expired','rejected','confirmed','ready','awaiting_admin')
 OR (NEW.status='ready' AND OLD.status!='checking')
 OR (NEW.status='awaiting_admin' AND OLD.status!='ready')
 OR (NEW.status='confirmed' AND NOT ((OLD.status='pending' AND OLD.type='deposit') OR (OLD.status='awaiting_admin' AND OLD.type='service')))
 THEN RAISE(ABORT,'BAD_TRANSITION') END;
 SELECT CASE WHEN json_type(OLD.data,'$.expiresAtMs') IS NOT 'integer' OR
 (NEW.status='expired') != (json_extract(OLD.data,'$.expiresAtMs') <= CAST(strftime('%s','now') AS INTEGER)*1000+CAST(substr(strftime('%f','now'),4,3) AS INTEGER))
 THEN RAISE(ABORT,'DEADLINE') END;
END;
CREATE TRIGGER IF NOT EXISTS sh7_apply_v1 AFTER UPDATE OF status ON orders
WHEN json_extract(OLD.data,'$.clockVersion')=1
BEGIN
 UPDATE accounts SET balance=round(balance+CASE OLD.type WHEN 'deposit' THEN json_extract(OLD.data,'$.net') ELSE -json_extract(OLD.data,'$.total') END,2),
 cashback=round(cashback+CASE OLD.type WHEN 'deposit' THEN coalesce(json_extract(OLD.data,'$.cashback'),0) ELSE 0 END,2),updatedAt=NEW.updatedAt
 WHERE NEW.status='confirmed' AND userId=OLD.userId AND (
 (OLD.type='deposit' AND json_type(OLD.data,'$.net') IN ('integer','real') AND json_extract(OLD.data,'$.net')>=0.01 AND coalesce(json_extract(OLD.data,'$.cashback'),0)>=0)
 OR (OLD.type='service' AND json_type(OLD.data,'$.total') IN ('integer','real') AND json_extract(OLD.data,'$.total') BETWEEN 0.01 AND balance));
 SELECT CASE WHEN NEW.status='confirmed' AND changes()!=1 THEN RAISE(ABORT,'CHECK_BALANCE_OR_AMOUNT') END;
 UPDATE ledger SET data=json_set(data,'$.status',NEW.status,'$.updatedAt',NEW.updatedAt,'$.total',json_extract(NEW.data,'$.total'),'$.fee',json_extract(NEW.data,'$.fee'),'$.readyAt',json_extract(NEW.data,'$.readyAt'),'$.stageStartedAtMs',json_extract(NEW.data,'$.stageStartedAtMs'),'$.replyText',json_extract(NEW.data,'$.replyText'),'$.expiresAtMs',json_extract(NEW.data,'$.expiresAtMs'),'$.amount',CASE OLD.type WHEN 'deposit' THEN json_extract(NEW.data,'$.net') ELSE coalesce(json_extract(NEW.data,'$.total'),0) END,'$.net',coalesce(json_extract(NEW.data,'$.net'),json_extract(NEW.data,'$.amount'),0),'$.paid',coalesce(json_extract(NEW.data,'$.paid'),json_extract(NEW.data,'$.total'),0),'$.cashback',coalesce(json_extract(NEW.data,'$.cashback'),0)) WHERE userId=OLD.userId AND reqId=OLD.reqId;
 SELECT CASE WHEN changes()!=1 THEN RAISE(ABORT,'MISSING_LEDGER') END;
END;
-- Same-type exclusivity at insertion, without blocking deposits during service.
CREATE TRIGGER IF NOT EXISTS sh7_insert_v1 BEFORE INSERT ON orders
WHEN json_extract(NEW.data,'$.clockVersion')=1
BEGIN
 SELECT CASE WHEN EXISTS(SELECT 1 FROM orders WHERE userId=NEW.userId AND type=NEW.type AND status IN ('pending','ready','checking','awaiting_admin') AND (coalesce(json_extract(data,'$.clockVersion'),0)!=1 OR json_extract(data,'$.expiresAtMs')>CAST(strftime('%s','now') AS INTEGER)*1000+CAST(substr(strftime('%f','now'),4,3) AS INTEGER))) THEN RAISE(ABORT,'ACTIVE_OP') END;
 SELECT CASE WHEN NEW.status='awaiting_admin' AND NOT EXISTS(SELECT 1 FROM accounts WHERE userId=NEW.userId AND balance>=json_extract(NEW.data,'$.total')) THEN RAISE(ABORT,'INSUFFICIENT') END;
END;
