create table albums (
    id             uuid primary key,
    owner_id       uuid          not null references users (id),
    name           varchar(128)  not null,
    description    varchar(1024),
    cover_asset_id uuid          references assets (id) on delete set null,
    created_at     timestamptz   not null,
    updated_at     timestamptz   not null
);

create table album_assets (
    album_id uuid        not null references albums (id) on delete cascade,
    asset_id uuid        not null references assets (id) on delete cascade,
    added_at timestamptz not null,
    primary key (album_id, asset_id)
);

create index albums_owner_idx on albums (owner_id, name);
create index album_assets_asset_idx on album_assets (asset_id);
