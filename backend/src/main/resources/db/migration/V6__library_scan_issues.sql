create table library_scan_issues (
    id          bigserial primary key,
    library_id  uuid          not null references external_libraries (id) on delete cascade,
    kind        varchar(16)   not null,
    path        varchar(1024) not null,
    message     varchar(2048) not null,
    occurred_at timestamptz   not null
);

create index library_scan_issues_library_idx on library_scan_issues (library_id, kind);
