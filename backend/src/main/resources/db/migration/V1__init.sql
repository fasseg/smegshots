create table users (
    id            uuid primary key,
    username      varchar(64)  not null unique,
    password_hash varchar(255) not null,
    display_name  varchar(128) not null,
    admin         boolean      not null default false,
    created_at    timestamptz  not null
);

create table api_tokens (
    id           uuid primary key,
    user_id      uuid         not null references users (id) on delete cascade,
    token_hash   varchar(64)  not null unique,
    device_name  varchar(128) not null,
    created_at   timestamptz  not null,
    last_used_at timestamptz
);

create table assets (
    id                 uuid primary key,
    owner_id           uuid         not null references users (id),
    checksum           varchar(64)  not null,
    status             varchar(16)  not null,
    media_kind         varchar(8)   not null,
    mime_type          varchar(64)  not null,
    original_file_name varchar(255) not null,
    size_bytes         bigint       not null,
    width              integer,
    height             integer,
    duration_ms        bigint,
    taken_at           timestamptz  not null,
    taken_at_local     timestamp    not null,
    camera_make        varchar(64),
    camera_model       varchar(64),
    latitude           double precision,
    longitude          double precision,
    device_id          varchar(64),
    device_asset_id    varchar(64),
    original_path      varchar(512),
    has_thumbnail      boolean      not null default false,
    created_at         timestamptz  not null,
    updated_at         timestamptz  not null,
    trashed_at         timestamptz,
    deleted_at         timestamptz,
    constraint assets_owner_checksum_unique unique (owner_id, checksum)
);

create index assets_timeline_idx on assets (owner_id, status, taken_at desc, id desc);
create index assets_changes_idx on assets (owner_id, updated_at, id);
create index assets_trash_idx on assets (status, trashed_at);
