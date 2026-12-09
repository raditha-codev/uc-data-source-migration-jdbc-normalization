-- Keeps the CDW_PMT_HIST.PMT_SEQ_NBR of migrated payments; the API exposes it as paymentId.
-- NULL for payments created natively in the modern schema.

ALTER TABLE payments ADD COLUMN legacy_seq_nbr VARCHAR(20);
ALTER TABLE payments ADD CONSTRAINT uq_payments_legacy_seq_nbr UNIQUE (legacy_seq_nbr);
