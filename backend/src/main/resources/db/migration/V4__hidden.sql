alter table assets add column hidden boolean not null default false;
alter table albums add column hidden boolean not null default false;
alter table users add column hidden_pin_hash varchar(255);
alter table api_tokens add column hidden_unlocked_until timestamptz;

drop index assets_timeline_idx;
create index assets_timeline_idx on assets (owner_id, status, hidden, taken_at desc, id desc);
