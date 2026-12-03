alter table assets add column edited_at timestamptz;
alter table assets add column edited_width integer;
alter table assets add column edited_height integer;
alter table assets add column content_version integer not null default 0;

create table asset_edits (
    asset_id   uuid primary key references assets (id) on delete cascade,
    recipe     text         not null,
    file_path  varchar(512) not null,
    size_bytes bigint       not null,
    width      integer      not null,
    height     integer      not null,
    created_at timestamptz  not null,
    updated_at timestamptz  not null
);
