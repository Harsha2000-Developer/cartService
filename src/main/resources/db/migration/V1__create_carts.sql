-- Shopping carts, one per user. revision is the optimistic-lock version and goes up with every change.
create table carts (
    user_id     uuid                     primary key,
    revision    bigint                   not null,
    updated_at  timestamp with time zone not null
);

create table cart_items (
    user_id     uuid    not null references carts (user_id),
    product_id  uuid    not null,
    quantity    integer not null check (quantity between 1 and 100),
    primary key (user_id, product_id)
);

-- Local copies fed by users.v1 and products.v1.
create table known_users (
    user_id  uuid         primary key,
    name     varchar(120) not null
);

create table known_products (
    product_id  uuid           primary key,
    name        varchar(160)   not null,
    price       numeric(12, 2) not null,
    active      boolean        not null,
    revision    bigint         not null
);

-- Idempotent consumer: IDs of events already handled.
create table processed_events (
    event_id      uuid                     primary key,
    event_type    varchar(200)             not null,
    processed_at  timestamp with time zone not null
);

create index ix_processed_events_processed_at on processed_events (processed_at);

-- Transactional outbox: events saved with the change that caused them, then relayed to Kafka.
create table outbox_messages (
    id            uuid                     primary key,
    topic         varchar(200)             not null,
    message_key   varchar(200)             not null,
    event_type    varchar(200)             not null,
    payload       jsonb                    not null,
    created_at    timestamp with time zone not null,
    published_at  timestamp with time zone,
    attempts      integer                  not null default 0
);

create index ix_outbox_pending on outbox_messages (created_at, id) where published_at is null;
create index ix_outbox_published on outbox_messages (published_at) where published_at is not null;
