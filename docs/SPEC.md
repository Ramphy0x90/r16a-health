# Pulse specification

Pulse is a self-hosted uptime and health monitor. One deployment serves many accounts. Each account
owns its monitors, folders, alert channels and maintenance windows, and no account can see another
account's data. This document describes what the system does. DECISIONS.md explains why, and
OPERATING.md explains how to run it.

## 1. Scope

In scope: HTTP(S) checks, TCP port checks, TLS certificate checks, push heartbeats for jobs, incidents,
alerts through Telegram and email, maintenance windows, dashboards with uptime history, and an
operator command for rotating the encryption key.

Out of scope: public status pages, team accounts and roles, billing, browser or synthetic transaction
checks, mobile apps, and multi-region probing. A single process runs the checks, so every check runs
from the network position of the server.

## 2. Accounts

- Registration is controlled by `PULSE_REGISTRATION_ENABLED`. The Kubernetes manifest turns it off.
- Usernames are lowercase, 3 to 32 characters, from `a-z 0-9 _ . -`, and start with a letter or digit.
- Passwords are 12 to 256 characters and are stored with Argon2id.
- Sign in is throttled per account (5 failures in 15 minutes locks the account for 15 minutes) and per
  client address (30 failures in 15 minutes). Both counters live in PostgreSQL so every replica sees them.
- Sessions are stored in PostgreSQL. A session ends when it is idle for 12 hours, on sign out, or when
  the user revokes it from the sessions list. Changing the password ends all other sessions.

## 3. Monitor types

| Type | Target | What counts as up |
|---|---|---|
| HTTP | Absolute URL, method, expected status (codes or ranges, default 200-299), optional body, headers, authentication, assertions | Expected status, every assertion passes, response within the timeout |
| TCP | Host and port | A TCP connection opens within the timeout |
| TLS | Host and port, optional SNI | A handshake succeeds and the certificate is not expired |
| HEARTBEAT | A ping URL that the job calls | A ping arrives inside the schedule plus the grace period |

HTTP assertions: body contains, body does not contain, JSON path equals, response header equals or
contains, and maximum response time. Case sensitivity is a setting. A failing assertion is named in the
monitor, the check history and the alert.

HTTP authentication: none, bearer token, API key header, or basic. Secrets are sealed at rest and are
never returned by the API. An empty secret field on update keeps the stored value.

Timeouts run from 500 ms to 60 s. Responses are read up to 1 MiB and at most the first 1 KiB is stored as
a snippet, and only for failed checks.

## 4. Scheduling

- Interval schedules run every 30 seconds to 24 hours. Each run is delayed by up to 5 seconds of jitter so
  that many monitors do not fire at the same instant.
- Cron schedules use six fields (second, minute, hour, day, month, weekday) in a named time zone.
- A worker claims due monitors with `FOR UPDATE SKIP LOCKED`, so several replicas never run one monitor
  twice. The check itself runs outside the database transaction.
- At most `PULSE_MAX_CONCURRENT_CHECKS` checks (default 200) run at once per process.
- A paused monitor is not run and sends no alerts. Resuming it schedules the next run immediately.

## 5. Check semantics and safety

Outbound checks are the most exposed part of the system, so the following rules are enforced in code.

- Every hostname is resolved, and every resolved address is validated before a connection opens. The
  connection is made to the validated address, so a second DNS answer cannot change the target.
- Private, loopback, link-local, multicast, any-local and carrier NAT addresses are refused, and so is
  cloud metadata (169.254.169.254). `PULSE_ALLOW_PRIVATE_TARGETS=true` lifts the private range refusal for
  operators who monitor their own LAN, and never lifts the metadata refusal.
- Redirects are followed by hand. Each hop repeats the same checks. A monitor follows at most its configured
  number of redirects, 5 by default and 10 at most.
- Only http and https are allowed for HTTP monitors. Header names that could break the request, such as
  Host and Transfer-Encoding, are refused.
- TLS checks record the certificate fingerprint and its expiry. A certificate that is already expired is a
  failed check. A self-signed or untrusted certificate is a failed check with the reason named.

## 6. Health states

Each monitor has a stored state and a displayed state.

Stored states: PENDING (no decision yet), UP, DEGRADED (the check succeeded but an HTTP response was
slow or only partly matched, and the monitor opted in to degraded alerts), DOWN.

Displayed states add PAUSED (monitor paused) and MAINTENANCE (a window covers it). Both suppress alerts.

Transitions use two thresholds per monitor. `failureThreshold` consecutive failures (default 2) move the
monitor to DOWN, and `recoveryThreshold` consecutive successes (default 1) move it back to UP. After a
first failure the monitor is checked again after 10 seconds, so a brief blip is confirmed quickly without
waiting a full interval.

Each transition is stored in the same transaction as the check result, the incident and the alert
messages. A state change is never stored without its alert, and an alert is never queued for a state that
was not stored.

## 7. Incidents

An incident opens with a DOWN transition and resolves with the RECOVERED transition. A monitor has at most
one open incident, enforced by a partial unique index. The incident records when it opened, when it
resolved, and the cause at opening.

## 8. Alerts

Channels are Telegram chats (bot token and chat id) and email lists (up to 10 addresses, through Resend).
Each channel is stored sealed, and the API only returns a masked hint: the last four characters of a chat
id, and the first letter of each address.

A monitor sends to its own channels, plus the channels of every folder above it when inheritance is on.
Disabled channels are skipped.

Events: DOWN, RECOVERED, DEGRADED (opt-in), DOWN_REMINDER (repeats while a monitor stays down, when the
monitor sets a renotify interval of 5 minutes to 7 days), and TLS_EXPIRING (sent once per certificate
fingerprint for each warning threshold; the defaults are 30, 14, 7 and 1 days).

Delivery goes through an outbox table. A message is retried up to 5 times with exponential backoff starting
at 30 seconds. After the fifth failure the row is marked FAILED and kept, so the channel's delivery log
shows what happened. Failures are stored as a short generic reason. Telegram error text is never stored,
because it can contain the bot token.

Every value in a Telegram message is HTML escaped. Email bodies are escaped too, and they are plain text
with a simple HTML copy.

A channel test sends one message immediately and reports the result. It writes nothing to the outbox.

## 9. Heartbeats

Each push monitor has a ping URL with a random token of 32 bytes. Only the SHA-256 of the token is used to
look it up. The URL is `/api/v1/hb/{token}`, with `/start` and `/fail` variants.

- Any valid ping records the time, and an optional message of up to 1 KiB is kept.
- An unknown token and a valid token get the same response, so the endpoint cannot be used to discover
  tokens.
- Bodies are capped at 10 KB, and requests are rate limited per token and per client address.
- Rotating the token invalidates the old URL at once.
- A job that does not ping inside its schedule plus its grace period is recorded as a failed check. It becomes
  DOWN once the failure threshold is reached, like any other failing monitor.

## 10. Maintenance windows

A window targets one monitor or one folder. A folder window covers its monitors and every monitor in
subfolders. A window lasts at most 31 days. During a window the covered monitors are not checked, send no
alerts, and show MAINTENANCE. Checks that were due during the window are skipped, not replayed.

## 10.1 Dashboard and history

The overview lists folders with their worst state, open incidents, and each monitor's state, latency,
uptime for 24 hours, and a 24 cell hourly strip.

Uptime is the share of checks that were not DOWN. DEGRADED counts as up. A monitor with no checks shows "no
data", never 100 percent.

Uptime and charts combine two sources. Raw results are kept for 30 days. Older hours are folded into hourly
rollups, which keep the count, failures, latency minimum, average, 95th percentile and maximum. An hour is
rolled up only when every one of its raw results is older than the raw retention cut, so no hour is
counted twice.

Response time charts show raw points for ranges up to 24 hours and hourly buckets for 7 and 30 days. Gaps
are drawn where no check ran.

Rollups are kept for 400 days. Delivered outbox rows and failed outbox rows are kept for 30 days.

## 10.2 Visual tokens and contrast

Colour comes from `packages/design-tokens/tokens.css`. Every semantic colour is an HSL value, and a theme
remaps the semantic tokens. Light and dark follow the system setting. Each state always shows its word, so
colour is never the only signal.

The ratios below are WCAG 2.2 contrast ratios computed from the declared values.

| Theme | Pairing | Ratio | Required | Result |
|---|---|---|---|---|
| Light | Body text on page | 16.21 | 4.5 | pass |
| Light | Body text on panel | 17.13 | 4.5 | pass |
| Light | Secondary text on page | 5.40 | 4.5 | pass |
| Light | Secondary text on panel | 5.71 | 4.5 | pass |
| Light | Button label on primary | 5.34 | 4.5 | pass |
| Light | Link on panel | 5.34 | 4.5 | pass |
| Light | Up badge text on up soft | 6.92 | 4.5 | pass |
| Light | Down badge text on down soft | 6.36 | 4.5 | pass |
| Light | Degraded badge text on degraded soft | 5.75 | 4.5 | pass |
| Light | Paused badge text on paused soft | 6.95 | 4.5 | pass |
| Light | Pending badge text on pending soft | 7.11 | 4.5 | pass |
| Light | Maintenance badge text on maintenance soft | 8.15 | 4.5 | pass |
| Light | Alert text on danger soft | 5.30 | 4.5 | pass |
| Light | Focus ring on panel (non text) | 4.20 | 3.0 | pass |
| Dark | Body text on page | 17.12 | 4.5 | pass |
| Dark | Body text on panel | 16.00 | 4.5 | pass |
| Dark | Secondary text on page | 7.84 | 4.5 | pass |
| Dark | Secondary text on panel | 7.33 | 4.5 | pass |
| Dark | Button label on primary | 16.40 | 4.5 | pass |
| Dark | Link on panel | 11.90 | 4.5 | pass |
| Dark | Up badge text on up soft | 9.67 | 4.5 | pass |
| Dark | Down badge text on down soft | 7.48 | 4.5 | pass |
| Dark | Degraded badge text on degraded soft | 10.38 | 4.5 | pass |
| Dark | Paused badge text on paused soft | 8.14 | 4.5 | pass |
| Dark | Pending badge text on pending soft | 8.55 | 4.5 | pass |
| Dark | Maintenance badge text on maintenance soft | 9.12 | 4.5 | pass |
| Dark | Alert text on danger soft | 6.12 | 4.5 | pass |
| Dark | Focus ring on panel (non text) | 11.68 | 3.0 | pass |

Measured on the rendered page: not yet. The browser checks in OPERATING.md are the place to add them.

## 11. Security model

- Every query on user owned data is scoped by the signed in user id. A foreign id returns 404, the same as
  a missing id, so ids cannot be probed.
- Stored secrets (monitor credentials, heartbeat tokens, channel tokens and recipients) are sealed with
  AES-256-GCM. The associated data binds each value to its row and field, so a value cannot be moved to
  another row. The key id is written in front of each value, which lets the key rotate without downtime.
- Logs never contain secrets, request bodies, cookies, or full client addresses. The access log keeps an
  IPv4 /24 or an IPv6 /48.
- CSRF protection uses the double submit cookie pattern. A mutating request that carries a session cookie must also
  send an Origin that is the public URL or listed in `PULSE_ALLOWED_ORIGINS`. The dev profile allows the Angular dev
  server on port 4200.
- The web app sends a Content Security Policy that allows scripts from its own origin only.
- Containers run as a non root user with a read only root filesystem, all capabilities dropped, no new
  privileges, and the RuntimeDefault seccomp profile.

## 12. API summary

All endpoints live under `/api/v1`. Responses are JSON, and errors carry a `message` field that is safe to show.

| Area | Endpoints |
|---|---|
| Session | `GET /auth/session`, `POST /auth/login`, `POST /auth/register`, `POST /auth/logout`, `GET /me`, `POST /me/password`, `GET /me/sessions`, `DELETE /me/sessions/{handle}` |
| Folders | `GET /folders`, `POST /folders`, `PUT /folders/{id}`, `PUT /folders/{id}/channels`, `POST /folders/{id}/pause`, `POST /folders/{id}/resume`, `DELETE /folders/{id}` |
| Monitors | `GET /monitors/{id}`, `POST /monitors`, `PUT /monitors/{id}`, `POST /monitors/{id}/duplicate`, `DELETE /monitors/{id}`, `POST /monitors/{id}/pause`, `POST /monitors/{id}/resume`, `POST /monitors/{id}/check`, `POST /monitors/{id}/token/rotate`, `POST /monitors/test`, `POST /monitors/schedule/preview` |
| Dashboard | `GET /dashboard/overview`, `GET /dashboard/monitors/{id}`, `GET /dashboard/monitors/{id}/series` |
| Incidents | `GET /incidents` |
| Channels | `GET /channels`, `POST /channels`, `PUT /channels/{id}`, `DELETE /channels/{id}`, `POST /channels/{id}/test`, `GET /channels/{id}/deliveries` |
| Maintenance | `GET /maintenance`, `POST /maintenance`, `PUT /maintenance/{id}`, `DELETE /maintenance/{id}` |
| Heartbeat | `GET|HEAD|POST /hb/{token}`, `/hb/{token}/start`, `/hb/{token}/fail` (public) |
| Events | `GET /events` (server sent events: `ready`, `monitor`, `incident`) |

## 13. Data model

Tables: `app_user`, `spring_session`, `spring_session_attributes`, `login_throttle`, `folder`,
`notification_channel`, `folder_channel`, `monitor`, `monitor_channel`, `monitor_tag`, `check_result`,
`check_rollup_hourly`, `incident`, `maintenance_window`, `notification_outbox`, `cert_alert_sent`.

The schema is one Flyway migration, `V1__init.sql`, written for PostgreSQL 15. Only the owner role runs it.

## 14. Non-goals and known limits

- Live updates are fanned out inside one process, so the deployment runs one backend replica. Checks
  themselves are safe to run on several replicas.
- Heartbeat rate limits are per process. The login throttle is shared through PostgreSQL.
- Pulse does not verify that a channel belongs to the person it notifies. The operator decides who sees
  alerts.

## 15. Privacy summary

Pulse stores a username, a password hash, a time zone, session records, sealed channel tokens and recipients, the
results of checks, and the text of alerts. Failed checks keep up to 1 KiB of the monitored response. Login throttle
keys are hashes of client addresses and usernames. Access logs keep an anonymised network only, and the heartbeat
token is masked. The nginx error log is the one place a full client address can appear. The retention periods are
in OPERATING.md section 7, and erasure is described in OPERATING.md section 11.

Open privacy items, which must be resolved before inviting users other than the operator, are listed at the end of
DECISIONS.md.

## 16. Request limits

API request bodies are capped at 256 KiB, and chunked bodies are refused. Monitor request bodies are capped at 64 KiB
of text. The heartbeat endpoint accepts at most 10 KB.
