-- Payment tracking events per loan account.

-- Target for the composite FK below, so a history row's payment must belong to the same loan.
ALTER TABLE payments ADD CONSTRAINT uq_payments_id_loan UNIQUE (id, loan_account_id);

CREATE TABLE loan_payment_history (
    id                  BIGINT PRIMARY KEY AUTO_INCREMENT,
    loan_account_id     BIGINT NOT NULL,
    payment_id          BIGINT,
    event_type          VARCHAR(20) NOT NULL,      -- SCHEDULED, POSTED, REVERSED, NSF, LATE_FEE
    event_date          TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    amount              DECIMAL(10, 2),
    balance_after       DECIMAL(12, 2),
    notes               VARCHAR(500),
    created_at          TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    created_by          VARCHAR(50) DEFAULT 'system',

    FOREIGN KEY (loan_account_id) REFERENCES loan_accounts(id),
    -- Not checked when payment_id is NULL (events without a payment)
    FOREIGN KEY (payment_id, loan_account_id) REFERENCES payments(id, loan_account_id)
);

CREATE INDEX idx_loan_payment_history_loan ON loan_payment_history(loan_account_id);
