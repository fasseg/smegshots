create table external_libraries (
    id                    uuid primary key,
    owner_id              uuid          not null references users (id),
    name                  varchar(128)  not null,
    path                  varchar(1024) not null unique,
    created_at            timestamptz   not null,
    last_scan_started_at  timestamptz,
    last_scan_finished_at timestamptz,
    last_scan_error       varchar(1024),
    file_count            integer       not null default 0
);

alter table assets add column source varchar(16) not null default 'UPLOAD';
alter table assets add column library_id uuid references external_libraries (id) on delete set null;
alter table assets add column file_modified_at timestamptz;

create index assets_library_idx on assets (library_id, original_path);
