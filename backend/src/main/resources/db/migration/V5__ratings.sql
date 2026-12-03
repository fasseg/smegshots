alter table assets add column rating integer not null default 0;
alter table assets add constraint assets_rating_range check (rating between 0 and 3);
