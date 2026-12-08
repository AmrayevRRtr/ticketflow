-- Contract v1.5: a user cancellation records whether the payment is refunded.
alter table bookings add column refund_eligible boolean not null default false;
