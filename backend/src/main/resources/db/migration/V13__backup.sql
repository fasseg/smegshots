-- The admin's restic backup: one row with the settings as JSON (secrets included) and the outcome of the last runs.
create table backup_settings (
    id                      smallint primary key check (id = 1),
    settings                text          not null,
    updated_at              timestamptz   not null,
    last_backup_started_at  timestamptz,
    last_backup_finished_at timestamptz,
    last_backup_ok          boolean,
    last_backup_message     varchar(2000),
    last_success_at         timestamptz,
    last_check_finished_at  timestamptz,
    last_check_ok           boolean,
    last_check_message      varchar(2000),
    repository_bytes        bigint
);
