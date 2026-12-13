CREATE TABLE kvstore (key TEXT PRIMARY KEY,value TEXT NOT NULL);
CREATE TABLE accounts (userId TEXT PRIMARY KEY,username TEXT NOT NULL,password TEXT NOT NULL,balance REAL NOT NULL DEFAULT 0,cashback REAL NOT NULL DEFAULT 0,createdAt TEXT,updatedAt TEXT,displayName TEXT);
CREATE TABLE orders (reqId TEXT PRIMARY KEY,userId TEXT,type TEXT,status TEXT,data TEXT NOT NULL,createdAt TEXT,updatedAt TEXT);
CREATE TABLE ledger (reqId TEXT NOT NULL,userId TEXT NOT NULL,data TEXT NOT NULL,createdAt TEXT,PRIMARY KEY(userId,reqId));
