-- BillHub V2：分类锁定标记
-- category_locked = TRUE 表示分类由用户手动设定（或手动清空），规则重算时不再覆盖
ALTER TABLE transactions ADD COLUMN category_locked BOOLEAN NOT NULL DEFAULT FALSE;
