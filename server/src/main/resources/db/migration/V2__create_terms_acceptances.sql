create table terms_acceptances(
    user_id uuid not null references users(id) on delete cascade ,
    version integer not null ,
    accepted_at timestamptz not null,
    primary key (user_id,version)
)