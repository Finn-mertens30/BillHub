-- BillHub V4：W3b 订阅识别补充字段
-- first_charged_on：首次扣款日；charge_count：识别到的扣款次数；category_id：最近一笔扣款所属分类（分类被删时置空）
ALTER TABLE subscriptions ADD COLUMN first_charged_on DATE;
ALTER TABLE subscriptions ADD COLUMN charge_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE subscriptions ADD COLUMN category_id BIGINT REFERENCES categories (id) ON DELETE SET NULL;
CREATE UNIQUE INDEX uq_subscriptions_merchant_amount ON subscriptions (merchant_key, amount_cents);
