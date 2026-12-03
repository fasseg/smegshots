create table partner_shares (
    owner_id         uuid        not null references users (id) on delete cascade,
    partner_id       uuid        not null references users (id) on delete cascade,
    show_in_timeline boolean     not null default false,
    created_at       timestamptz not null,
    updated_at       timestamptz not null,
    primary key (owner_id, partner_id),
    constraint partner_shares_not_self check (owner_id <> partner_id)
);

create index partner_shares_partner_idx on partner_shares (partner_id);
