# Operating Pulse

This is the runbook. Everything here is a command you can run, and each section says what it changes.

## 1. Requirements

- Docker with the compose plugin, for a local run of the whole stack.
- Or a Kubernetes cluster with Traefik, cert-manager (ClusterIssuer `letsencrypt-prod`) and a PostgreSQL 15
  server reachable from the namespace.
- For development: JDK 25, Node 24.15 or later, and Docker for the local PostgreSQL.

## 2. Whole stack on one machine with compose

This is for a local run or a demonstration. Production runs on Kubernetes (section 3).

```sh
cd deploy/compose
cp .env.example .env
openssl rand -base64 32      # paste as PULSE_ENCRYPTION_KEY in .env, exactly 32 random bytes
docker compose --profile stack up -d --build
docker compose ps            # db and backend and web should be healthy, migrate should have exited 0
```

Open http://localhost:8080. The compose file binds to 127.0.0.1 only. Its database passwords are throwaway values
written in the file, so this setup must not be exposed to a network.

Without `--profile stack`, compose starts only the database and applies the schema. That is what a backend run from
an IDE needs.

Logs: `docker compose logs -f backend`. Each container keeps 3 files of 10 MB.

## 3. Kubernetes

One time, against the shared PostgreSQL:

```sh
kubectl -n r16a-databases exec -i deploy/postgres -- psql -U postgres \
  -v owner_pw='...' -v app_pw='...' < deploy/k8s/provision.sql
kubectl create namespace r16a-pulse
cp deploy/k8s/secret.example.yaml deploy/k8s/secret.yaml   # git ignored, fill it in
kubectl apply -f deploy/k8s/secret.yaml
```

Then push to `main`. The workflow builds, scans, pushes and rolls out both images.

The manifest turns registration off. To create the first account, edit `PULSE_REGISTRATION_ENABLED` to
`"true"` in `deploy/k8s/backend.yaml`, apply it, register, and set it back to `"false"`.

## 4. The encryption key

`PULSE_ENCRYPTION_KEY` seals every channel token, recipient list, monitor credential and heartbeat token.
Two rules follow from that:

- Back the key up separately from the database. A database backup without the key cannot be used to read
  sealed values. Losing the key means re-entering every channel and monitor credential.
- Never change it in place. Rotate it as described in section 6.

## 5. Backups

Take a logical backup of the database every day, and keep it for at least 14 days:

```sh
pg_dump --format=custom --no-owner "$PULSE_OWNER_URL" > pulse-$(date +%F).dump
```

Restore into an empty database with `pg_restore --no-owner --dbname "$TARGET_URL" pulse-YYYY-MM-DD.dump`. Then
start the backend. Flyway checks the schema, and the app refuses to start if the schema does not match.

## 6. Rotating the encryption key

Rotation is online. It needs one restart and one command.

1. Generate a new key: `openssl rand -base64 32`.
2. Set `PULSE_ENCRYPTION_KEY_PREVIOUS` to the current key, and `PULSE_ENCRYPTION_KEY` to the new key. Restart
   the backend. Values sealed with the old key still open, because the old key is still configured.
3. Re-seal everything under the new key:
   - Compose: `docker compose --profile stack run --rm backend rekey`
   - Kubernetes: `kubectl -n r16a-pulse exec deploy/r16a-pulse-backend -- java -jar /app/pulse.jar rekey`
   The command prints counts only, and exits.
4. Clear `PULSE_ENCRYPTION_KEY_PREVIOUS` and restart again.
5. Keep the old key somewhere safe for one backup cycle, in case a backup taken before the rotation has to be
   restored.

## 7. Retention

| Data | Kept for | Removed by |
|---|---|---|
| Raw check results | 30 days (`PULSE_RAW_RETENTION_DAYS`) | Hourly retention job, after folding into rollups |
| Hourly rollups | 400 days (`PULSE_ROLLUP_RETENTION_DAYS`) | Hourly retention job |
| Outbox rows (sent and failed) | 30 days | Hourly retention job |
| Sign in throttle rows | 1 day after the window | Hourly retention job |
| Sessions | 12 hours idle | Spring Session cleanup |
| Container logs | About 30 MB per container | Docker log rotation |
| Access logs | Network only (IPv4 /24, IPv6 /48), no user agent, no query string | nginx format in the web image |

Deleting an account removes its monitors, results, incidents, channels and windows through foreign key cascades.

## 8. Environment reference

| Variable | Default | Purpose |
|---|---|---|
| `PULSE_PUBLIC_URL` | none, required | Exact public address. Checked against the Origin header |
| `PULSE_ALLOWED_ORIGINS` | empty | Extra origins allowed to send cookie requests, comma separated, for example a dev server or a future domain |
| `PULSE_DATABASE_URL` | none, required | Runtime role connection, DML only |
| `PULSE_MIGRATE_DATABASE_URL` | none | Owner role, used only by `migrate` |
| `PULSE_ENCRYPTION_KEY` | none, required | 32 random bytes, base64 |
| `PULSE_ENCRYPTION_KEY_PREVIOUS` | empty | Only during rotation |
| `PULSE_REGISTRATION_ENABLED` | false | Allows new accounts |
| `PULSE_DEV_INSECURE_COOKIE` | false | Plain HTTP cookies, refused when the public URL is https |
| `PULSE_ALLOW_PRIVATE_TARGETS` | false | Allows checks of private addresses. Never the metadata range |
| `PULSE_TRUSTED_PROXY_CIDRS` | empty | Proxies whose X-Forwarded-For is believed |
| `PULSE_RESEND_API_KEY` | empty | Enables email channels |
| `PULSE_MAIL_FROM` | empty | Sender address for email channels |
| `PULSE_MIN_INTERVAL_SECONDS` | 30 | Shortest allowed interval |
| `PULSE_MAX_CONCURRENT_CHECKS` | 200 | Checks running at once per process |
| `PULSE_RAW_RETENTION_DAYS` | 30 | See section 7 |
| `PULSE_ROLLUP_RETENTION_DAYS` | 400 | See section 7 |
| `PULSE_WORKERS_ENABLED` | true | Set false to serve the API without running checks |

## 9. Verifying a deployment

These steps take a few minutes. Run them after every deploy.

1. Health: `curl -fsS http://localhost:8080/healthz` returns `ok`. On Kubernetes, use the public address
   `https://pulse.r16a.cloud/healthz`. Readiness is on the management port 8082, under `/actuator/health/readiness`.
2. Sign in: open the site, sign in, and check that the dashboard shows the live indicator.
3. Heartbeat round trip:
   - Create a heartbeat monitor named "smoke" with a 60 second grace period.
   - Copy its ping URL from the monitor page and call it: `curl -fsS -X POST "<ping url>"`.
   - Within a few seconds the monitor shows UP and its "Last ping" line updates.
4. HTTP check: create an HTTP monitor for a public address you control, with the expected status 200. Press
   "Check now". The result shows in "Recent checks" with a latency.
5. Private targets are refused: create an HTTP monitor for `http://127.0.0.1:8081/`. The save or the check
   must fail with a message that names the private address, and the check history must show no connection.
6. Alert path: create an email or Telegram channel, press "Send test", and confirm the message arrives. Then
   check "Delivery log" on the channel.
7. Isolation: sign in as a second account and open the first account's monitor id. The response is 404.
8. Cleanup: delete the smoke monitors.

Results that have not been checked this way are not verified. Record the date and the version you tested.

## 10. Troubleshooting

- Backend does not start with "PULSE_... is required" or "is a placeholder": a required secret is missing or
  still has its example value. The message names the variable and never prints the value.
- Backend exits right after start with a schema error: run `migrate` first, with the owner role.
- Checks show "Target blocked": the address is private or metadata. Use a public target, or set
  `PULSE_ALLOW_PRIVATE_TARGETS=true` on a network you own.
- Email refuses to save: `PULSE_RESEND_API_KEY` and `PULSE_MAIL_FROM` are not both set.
- Live indicator is missing: the reverse proxy buffers the event stream. The nginx block turns buffering off, and
  Traefik streams by default. Check the proxy config for `/api/v1/events`.

## 11. Account lockout, erasure and user data

**Clearing a sign in lock.** Five failures lock an account for 15 minutes. To clear it now, run as the owner role:

```sql
delete from login_throttle where throttle_key like 'acct:%';
```

This clears every account lock and no address lock. It does not change any password.

**Erasing a user.** There is no self-service deletion yet. An operator who receives an erasure request runs, as the
owner role, `delete from app_user where username = '<name>';`. Foreign keys remove the user's monitors, results,
incidents, channels, windows and outbox rows. Login throttle rows for that account expire within a day. Backups
still hold the data until they expire, so tell the user the backup window.

**What is stored about a user.** Username, password hash, time zone, sessions for at most 12 hours of idle time,
and sealed channel tokens and recipients. The address of a client that failed to sign in is stored only as a hash.
Failed checks keep up to 1 KiB of the response body for 30 days, and alert text is kept for 30 days.
