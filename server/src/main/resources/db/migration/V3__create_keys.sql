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
    public_key text,
    primary key (user_id, prekey_id)
)