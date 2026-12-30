create table users (
    id            varchar(64)  primary key,
    username      varchar(64)  not null,
    password_hash varchar(255) not null,
    role          varchar(32)  not null,
    created_at    timestamptz  not null default now(),
    version       bigint       not null default 0,
    constraint chk_users_role check (role in ('USER', 'ADMIN'))
);

create unique index uq_users_username_lower on users (lower(username));

alter table drivers
    add column owner_id varchar(64) references users (id) on delete restrict;

create index idx_drivers_owner_id on drivers (owner_id);
