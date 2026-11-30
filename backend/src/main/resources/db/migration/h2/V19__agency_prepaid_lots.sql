CREATE TABLE agency_lots (
 batch_id VARCHAR(36) PRIMARY KEY REFERENCES ticket_batches(id),
 booking_id VARCHAR(36) NOT NULL UNIQUE REFERENCES bookings(id),
 company NVARCHAR(150) NOT NULL, phone VARCHAR(20) NOT NULL
);
CREATE TABLE agency_issues (
 id VARCHAR(36) PRIMARY KEY,
 batch_id VARCHAR(36) NOT NULL REFERENCES agency_lots(batch_id),
 booking_id VARCHAR(36) NOT NULL UNIQUE REFERENCES bookings(id),
 quantity INT NOT NULL CHECK(quantity BETWEEN 1 AND 1000),
 guest_name NVARCHAR(150) NOT NULL, note NVARCHAR(500),
 created_by VARCHAR(100) NOT NULL, created_at DATETIMEOFFSET NOT NULL
);
CREATE INDEX ix_agency_issues_batch_date ON agency_issues(batch_id,created_at);
