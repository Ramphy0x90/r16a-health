-- Initial schema. Runs only under the owner role (pulse.mode=migrate). The runtime role gets
-- row level DML through the default privileges set up in deploy/compose/init-roles.sh and
-- deploy/k8s/provision.sql, so nothing here grants anything.
-- Written for PostgreSQL 15. The production cluster and the compose files use that major version.

create table app_user (
    id            uuid primary key,
    username      varchar(32)  not null,
    password_hash varchar(255) not null,
    time_zone     varchar(64)  not null default 'UTC',
    created_at    timestamptz  not null default now(),
    constraint app_user_username_key unique (username),
    constraint app_user_username_lower check (username = lower(username))
);

-- Spring Session JDBC schema (PostgreSQL). Managed here so the runtime role never runs DDL.
create table spring_session (
    primary_id            char(36)    not null,
    session_id            char(36)    not null,
    creation_time         bigint      not null,
    last_access_time      bigint      not null,
    max_inactive_interval int         not null,
    expiry_time           bigint      not null,
    principal_name        varchar(100),
    constraint spring_session_pk primary key (primary_id)
);
create unique index spring_session_ix1 on spring_session (session_id);
create index spring_session_ix2 on spring_session (expiry_time);
create index spring_session_ix3 on spring_session (principal_name);

create table spring_session_attributes (
    session_primary_id char(36)     not null,
    attribute_name     varchar(200) not null,
    attribute_bytes    bytea        not null,
    constraint spring_session_attributes_pk primary key (session_primary_id, attribute_name),
    constraint spring_session_attributes_fk foreign key (session_primary_id)
        references spring_session (primary_id) on delete cascade
);

-- Failed logins are counted per account and per client address, so throttling holds across
-- replicas. Rows are small and pruned by the retention job once their lock has expired.
create table login_throttle (
    throttle_key  varchar(160) primary key,
    failures      int         not null default 0,
    window_start  timestamptz not null default now(),
    locked_until  timestamptz
);

create table folder (
    id         uuid primary key,
    user_id    uuid         not null references app_user (id) on delete cascade,
    parent_id  uuid         references folder (id) on delete cascade,
    name       varchar(80)  not null,
    position   int          not null default 0,
    paused     boolean      not null default false,
    created_at timestamptz  not null default now()
);
create index folder_user_idx on folder (user_id);
create index folder_parent_idx on folder (parent_id);

create table notification_channel (
    id         uuid primary key,
    user_id    uuid         not null references app_user (id) on delete cascade,
    name       varchar(80)  not null,
    type       varchar(16)  not null check (type in ('TELEGRAM', 'EMAIL')),
    config_enc text         not null,
    enabled    boolean      not null default true,
    created_at timestamptz  not null default now(),
    updated_at timestamptz  not null default now()
);
create index notification_channel_user_idx on notification_channel (user_id);

create table folder_channel (
    folder_id  uuid not null references folder (id) on delete cascade,
    channel_id uuid not null references notification_channel (id) on delete cascade,
    primary key (folder_id, channel_id)
);

create table monitor (
    id                     uuid primary key,
    user_id                uuid         not null references app_user (id) on delete cascade,
    folder_id              uuid         references folder (id) on delete set null,
    name                   varchar(120) not null,
    type                   varchar(16)  not null check (type in ('HTTP', 'TCP', 'TLS', 'HEARTBEAT')),
    paused                 boolean      not null default false,
    state                  varchar(16)  not null default 'PENDING'
                                        check (state in ('PENDING', 'UP', 'DEGRADED', 'DOWN')),
    inherit_channels       boolean      not null default true,
    notify_degraded        boolean      not null default false,
    renotify_minutes       int          check (renotify_minutes is null or renotify_minutes between 5 and 10080),
    schedule_type          varchar(16)  not null check (schedule_type in ('INTERVAL', 'CRON')),
    interval_seconds       int          check (interval_seconds is null or interval_seconds between 30 and 86400),
    cron_expression        varchar(120),
    cron_zone              varchar(64),
    timeout_ms             int          not null default 10000 check (timeout_ms between 500 and 60000),
    failure_threshold      int          not null default 2 check (failure_threshold between 1 and 20),
    recovery_threshold     int          not null default 1 check (recovery_threshold between 1 and 20),
    -- Non secret configuration. Secret values live in secrets_enc, sealed with AAD bound to this row.
    config                 jsonb        not null,
    secrets_enc            text,
    heartbeat_mode         varchar(8)   check (heartbeat_mode is null or heartbeat_mode in ('PUSH', 'PULL')),
    heartbeat_token_hash   char(64)     unique,
    heartbeat_token_enc    text,
    heartbeat_grace_seconds int         check (heartbeat_grace_seconds is null or heartbeat_grace_seconds between 60 and 86400),
    tls_alerts_enabled     boolean      not null default false,
    tls_alert_days         varchar(64)  not null default '30,14,7,1',
    next_run_at            timestamptz  not null default now(),
    consecutive_failures   int          not null default 0,
    consecutive_successes  int          not null default 0,
    state_since            timestamptz,
    last_checked_at        timestamptz,
    last_latency_ms        int,
    last_error             varchar(500),
    last_failed_assertion  varchar(120),
    tls_expires_at         timestamptz,
    tls_fingerprint        char(64),
    heartbeat_last_ping_at  timestamptz,
    heartbeat_last_start_at timestamptz,
    heartbeat_last_message varchar(1024),
    last_notified_at       timestamptz,
    created_at             timestamptz  not null default now(),
    updated_at             timestamptz  not null default now(),
    constraint monitor_schedule_shape check (
        (schedule_type = 'INTERVAL' and interval_seconds is not null and cron_expression is null)
        or (schedule_type = 'CRON' and cron_expression is not null and cron_zone is not null)
    )
);
create index monitor_next_run_idx on monitor (next_run_at) where paused = false;
create index monitor_user_idx on monitor (user_id);
create index monitor_folder_idx on monitor (folder_id);

create table monitor_channel (
    monitor_id uuid not null references monitor (id) on delete cascade,
    channel_id uuid not null references notification_channel (id) on delete cascade,
    primary key (monitor_id, channel_id)
);

create table monitor_tag (
    monitor_id uuid        not null references monitor (id) on delete cascade,
    tag        varchar(40) not null,
    primary key (monitor_id, tag)
);
create index monitor_tag_tag_idx on monitor_tag (tag);

create table check_result (
    id               bigserial primary key,
    monitor_id       uuid        not null references monitor (id) on delete cascade,
    checked_at       timestamptz not null,
    status           varchar(16) not null check (status in ('UP', 'DEGRADED', 'DOWN')),
    status_code      int,
    latency_ms       int,
    failed_assertion varchar(120),
    error            varchar(300),
    body_snippet     varchar(1024),
    tls_expires_at   timestamptz,
    tls_fingerprint  char(64)
);
create index check_result_monitor_time_idx on check_result (monitor_id, checked_at desc);

-- Hourly aggregates. Hours are only rolled up when they are older than every raw row that is
-- kept, so uptime queries can union rollups and raw rows without counting an hour twice.
create table check_rollup_hourly (
    monitor_id uuid        not null references monitor (id) on delete cascade,
    bucket     timestamptz not null,
    total      int         not null,
    failures   int         not null,
    degraded   int         not null,
    min_ms     int,
    avg_ms     int,
    p95_ms     int,
    max_ms     int,
    primary key (monitor_id, bucket)
);

create table incident (
    id               uuid primary key,
    user_id          uuid         not null references app_user (id) on delete cascade,
    monitor_id       uuid         not null references monitor (id) on delete cascade,
    opened_at        timestamptz  not null,
    resolved_at      timestamptz,
    cause            varchar(500),
    last_notified_at timestamptz
);
create index incident_user_open_idx on incident (user_id, opened_at desc);
create unique index incident_one_open_per_monitor on incident (monitor_id) where resolved_at is null;

create table maintenance_window (
    id         uuid primary key,
    user_id    uuid         not null references app_user (id) on delete cascade,
    name       varchar(120) not null,
    starts_at  timestamptz  not null,
    ends_at    timestamptz  not null,
    folder_id  uuid         references folder (id) on delete cascade,
    monitor_id uuid         references monitor (id) on delete cascade,
    constraint maintenance_window_order check (ends_at > starts_at),
    constraint maintenance_window_one_target check (num_nonnulls(folder_id, monitor_id) = 1)
);
create index maintenance_window_user_idx on maintenance_window (user_id, ends_at);

create table notification_outbox (
    id              bigserial primary key,
    user_id         uuid         not null references app_user (id) on delete cascade,
    channel_id      uuid         not null references notification_channel (id) on delete cascade,
    monitor_id      uuid         references monitor (id) on delete set null,
    event           varchar(32)  not null,
    subject         varchar(300) not null,
    body_text       text         not null,
    status          varchar(16)  not null default 'PENDING' check (status in ('PENDING', 'SENT', 'FAILED')),
    attempts        int          not null default 0,
    next_attempt_at timestamptz  not null default now(),
    last_error      varchar(300),
    created_at      timestamptz  not null default now(),
    sent_at         timestamptz
);
create index notification_outbox_due_idx on notification_outbox (status, next_attempt_at);
create index notification_outbox_channel_idx on notification_outbox (channel_id, created_at desc);

-- One row per certificate fingerprint and threshold, so each expiry warning fires once.
create table cert_alert_sent (
    monitor_id  uuid        not null references monitor (id) on delete cascade,
    fingerprint char(64)    not null,
    days        int         not null,
    sent_at     timestamptz not null default now(),
    primary key (monitor_id, fingerprint, days)
);
