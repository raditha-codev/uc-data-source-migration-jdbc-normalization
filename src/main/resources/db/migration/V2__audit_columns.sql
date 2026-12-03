-- Audit columns for the modern schema (created_at/updated_at already exist on
-- borrowers, loan_accounts and payments; loan_products had none).

ALTER TABLE borrowers ADD COLUMN created_by VARCHAR(50) DEFAULT 'system';

ALTER TABLE loan_accounts ADD COLUMN created_by VARCHAR(50) DEFAULT 'system';

ALTER TABLE payments ADD COLUMN created_by VARCHAR(50) DEFAULT 'system';

ALTER TABLE loan_products ADD COLUMN created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE loan_products ADD COLUMN updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE loan_products ADD COLUMN created_by VARCHAR(50) DEFAULT 'system';
