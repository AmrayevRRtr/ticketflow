create table identity_refresh_tokens (
    token_hash varchar(64) primary key,
    user_id uuid not null references identity_users(id) on delete cascade,
    expires_at timestamptz not null,
    revoked_at timestamptz
);
create index idx_identity_refresh_user on identity_refresh_tokens (user_id);
