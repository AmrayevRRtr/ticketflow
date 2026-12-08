create table payments (
    id             uuid primary key,
    booking_id     uuid         not null,
    user_id        uuid         not null,
    amount_minor   bigint       not null,
    currency       varchar(3)   not null,
    status         varchar(16)  not null,
    failure_reason varchar(32),
    refund_reason  varchar(255),
    created_at     timestamptz  not null,
    updated_at     timestamptz  not null,
    version        bigint       not null,
    constraint uq_payments_booking_id unique (booking_id),
    constraint ck_payments_amount_positive check (amount_minor > 0),
    constraint ck_payments_status check (status in ('PENDING', 'SUCCEEDED', 'FAILED', 'REFUNDED'))
);

create index ix_payments_user_created on payments (user_id, created_at);
create index ix_payments_status_created on payments (status, created_at);

create table payment_attempts (
    id             uuid primary key,
    payment_id     uuid        not null references payments (id) on delete cascade,
    attempt_number int         not null,
    approved       boolean     not null,
    failure_reason varchar(32),
    attempted_at   timestamptz not null,
    constraint uq_payment_attempts_number unique (payment_id, attempt_number),
    constraint ck_payment_attempts_number check (attempt_number between 1 and 3)
);
