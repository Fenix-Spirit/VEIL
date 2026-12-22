create table sessions(
    id uuid primary key ,
    user_id uuid not null references users (id) on delete cascade ,
    device_id uuid not null ,
    access_token_hash text unique not null ,
    refresh_token_hash text unique not null ,
    access_expires_at timestamptz not null ,
    refresh_expires_at timestamptz not null ,
    created_at timestamptz not null ,
    family_id uuid not null ,
    revoked_at timestamptz,
    rotated_at timestamptz
);
create index sessions_user_id_idx on sessions (user_id);
create index sessions_family_id_idx on sessions (family_id);