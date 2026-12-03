alter table assets drop constraint assets_rating_range;
alter table assets add constraint assets_rating_range check (rating between 0 and 5);
