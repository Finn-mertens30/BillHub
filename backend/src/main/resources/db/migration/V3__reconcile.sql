-- BillHub V3：W2.5 口径对账字段
-- related_tx_id：退款入账所冲抵的原支出交易 id；kind_locked：kind 被用户手动指定，对账重算时不覆盖
ALTER TABLE transactions ADD COLUMN related_tx_id BIGINT REFERENCES transactions (id);
ALTER TABLE transactions ADD COLUMN kind_locked BOOLEAN NOT NULL DEFAULT FALSE;
