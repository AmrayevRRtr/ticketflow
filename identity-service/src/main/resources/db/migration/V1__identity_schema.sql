create table identity_users (
    id uuid primary key,
    email varchar(254) not null,
    password_hash varchar(60) not null,
    display_name varchar(100) not null,
    failed_attempts integer not null check (failed_attempts between 0 and 5),
    locked_until timestamptz,
    constraint uq_identity_users_email unique (email)
);

create table identity_user_roles (
    user_id uuid not null references identity_users(id) on delete cascade,
    role varchar(16) not null check (role in ('ATTENDEE', 'ORGANISER', 'ADMIN')),
    primary key (user_id, role)
);
create index idx_identity_user_role on identity_user_roles (role);

create table identity_login_records (
    id uuid primary key,
    user_id uuid not null references identity_users(id) on delete cascade,
    occurred_at timestamptz not null,
    outcome varchar(20) not null check (outcome in ('SUCCESS', 'BAD_CREDENTIALS', 'ACCOUNT_LOCKED'))
);
create index idx_identity_login_user_time on identity_login_records (user_id, occurred_at desc, id);

create table identity_role_guard (id integer primary key check (id = 1));
insert into identity_role_guard (id) values (1);
