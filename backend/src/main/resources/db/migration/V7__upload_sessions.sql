create table upload_sessions (
    id              uuid primary key,
    owner_id        uuid         not null references users (id) on delete cascade,
    checksum        varchar(64)  not null,
    file_name       varchar(255) not null,
    mime_type       varchar(64)  not null,
    taken_at        timestamptz,
    time_zone       varchar(64),
    device_id       varchar(64),
    device_asset_id varchar(64),
    size            bigint       not null,
    created_at      timestamptz  not null,
    updated_at      timestamptz  not null,
    constraint upload_sessions_owner_checksum_unique unique (owner_id, checksum)
);

create index upload_sessions_updated_idx on upload_sessions (updated_at);
