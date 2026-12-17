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

insert into users (id, username, password_hash, role)
values ('usr-admin', 'admin', '$2a$10$kX5J63WlWfJ7n8edsGNt4O3Yqwbaa64q72xV70LGV3ZHJx1NjmxWW', 'ADMIN'),
       ('usr-legacy', 'legacy', '$2a$10$5/IVYQaEiAZeBv9kt0cZKulNCjBbR6FdFj0qzg/tWyGw39XGpGoYu', 'USER')
on conflict (id) do nothing;

alter table drivers
    add column owner_id varchar(64);

update drivers
set owner_id = 'usr-legacy'
where owner_id is null;

alter table drivers
    alter column owner_id set not null;

alter table drivers
    add constraint drivers_owner_id_fkey foreign key (owner_id) references users (id) on delete restrict;

create index idx_drivers_owner_id on drivers (owner_id);
