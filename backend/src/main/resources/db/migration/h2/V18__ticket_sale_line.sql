ALTER TABLE tickets ADD booking_line_id BIGINT REFERENCES booking_lines(id);
CREATE INDEX ix_tickets_booking_line ON tickets(booking_line_id);
CREATE INDEX ix_booking_lines_booking ON booking_lines(booking_id);
-- Existing tickets are not backfilled: multiple lines may draw from the same stock pool.
