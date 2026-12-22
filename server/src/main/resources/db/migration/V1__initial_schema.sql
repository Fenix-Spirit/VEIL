create table users(
    id uuid primary key,
    username text unique not null,
    password_hash text not null
);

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

create table key_bundles(
    user_id uuid primary key references users (id) on delete cascade ,
    suite integer not null ,
    identity_signing_key text not null ,
    identity_agreement_key text	not null ,
    identity_agreement_signature text not null ,
    signed_prekey_id integer not null ,
    signed_prekey text not null ,
    signed_prekey_signature	text not null
);
create table one_time_prekeys(
    user_id uuid references key_bundles (user_id) on delete cascade ,
    prekey_id integer not null,
    public_key text not null,
    primary key (user_id, prekey_id)
);

create table queued_messages(
    recipient_id uuid not null references users (id) on delete cascade ,
    id uuid not null ,
    sender_id uuid not null references users (id) on delete cascade ,
    payload text not null ,
    received_at timestamptz not null ,
    seq bigint not null generated always as identity ,
    primary key (recipient_id,id)
);
create index queued_messages_sender_id_idx on queued_messages (sender_id);
create index queued_messages_received_at_idx on queued_messages (received_at);