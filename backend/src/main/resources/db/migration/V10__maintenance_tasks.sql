-- One-time jobs that ran after an upgrade, by name.
create table maintenance_tasks (
    name    varchar(100) primary key,
    done_at timestamptz  not null
);
