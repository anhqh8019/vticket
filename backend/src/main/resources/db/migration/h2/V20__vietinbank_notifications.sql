CREATE TABLE vietinbank_intents (
 reference VARCHAR(23) PRIMARY KEY,
 booking_id VARCHAR(36) NOT NULL UNIQUE REFERENCES bookings(id),
 provider_id VARCHAR(5) NOT NULL,
 receiving_account VARCHAR(20) NOT NULL,
 account_name NVARCHAR(150) NOT NULL,
 amount DECIMAL(18,0) NOT NULL,
 created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
 expires_at TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
CREATE TABLE vietinbank_receipts (
 id VARCHAR(36) PRIMARY KEY,
 provider_id VARCHAR(5) NOT NULL,
 trans_id VARCHAR(50) NOT NULL,
 msg_id VARCHAR(50) NOT NULL,
 payload_hash VARCHAR(64) NOT NULL,
 request_json NVARCHAR(10000) NOT NULL,
 intent_reference VARCHAR(23) REFERENCES vietinbank_intents(reference),
 booking_id VARCHAR(36) REFERENCES bookings(id),
 amount DECIMAL(18,0) NOT NULL,
 transaction_at TIMESTAMP(6) WITH TIME ZONE,
 received_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
 state VARCHAR(16) NOT NULL,
 reason VARCHAR(64),
 response_code VARCHAR(5) NOT NULL,
 CONSTRAINT uq_vietinbank_trans UNIQUE(provider_id,trans_id)
);
CREATE INDEX ix_vietinbank_receipts_review ON vietinbank_receipts(state,received_at);
