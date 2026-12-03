-- Hidden content is a plain visibility flag now; the PIN lock moved to the clients.
alter table users drop column if exists hidden_pin_hash;
alter table api_tokens drop column if exists hidden_unlocked_until;
