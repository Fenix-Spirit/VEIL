create table users(
    id uuid primary key,
    username text unique not null,
    password_hash text not null
);