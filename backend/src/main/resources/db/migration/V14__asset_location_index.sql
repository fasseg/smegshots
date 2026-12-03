-- The map groups and lists items by position; most rows of a library have none.
create index assets_location_idx on assets (owner_id, latitude, longitude) where latitude is not null;
