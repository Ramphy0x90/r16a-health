# Decisions

Each entry records a choice, the reason, and what would change it. Items marked REVIEW are the ones
to read first, because they trade convenience for safety or are easy to get wrong later.

## D1. Spring Boot 4.2 with JPA for configuration and JdbcClient for results (REVIEW)

Monitors, folders, channels and windows are edited as objects, so JPA entities fit. Check results are
written at a rate of one row per check, and they are read as aggregates. `JdbcClient` keeps those writes
and queries explicit, and avoids per row entity overhead and the dirty checking that comes with it.

Revisit if the monitor count grows into the tens of thousands and the schedule query shows up in profiles.

## D2. Argon2id for passwords (REVIEW)

Spring Security's Argon2 encoder with Bouncy Castle on the classpath, parameters 16/32/1/65536/3: a 16 byte
salt, 32 byte hash, one lane, 64 MiB of memory and 3 passes. That is stronger than Spring's own default of
16 MiB and 2 passes. The memory cost is the number to tune on the real hardware, and a login should be
measured there before the values are trusted. The encoder is never replaced by hand written hashing.

## D3. Sessions in PostgreSQL through Spring Session JDBC

A session survives a restart and is shared by every replica. Session ids are never stored in the clear
in the admin list: the list shows a SHA-256 handle, and revoking uses the handle.

## D4. Sealed secrets with AES-256-GCM and key ids (REVIEW)

Secrets use `javax.crypto` directly through `SecretBox`, which is a thin wrapper, not a new primitive.
The key id is the first four bytes of SHA-256 of the key, written with each value. Rotation adds the old
key as `PULSE_ENCRYPTION_KEY_PREVIOUS`, runs `rekey`, and then removes it. Associated data binds each
value to its row and field.

Losing the current key makes every sealed value unreadable. OPERATING.md says so, and says to back the key
up separately from the database.

## D5. Outbound checks validate every address and connect to it (REVIEW)

A DNS name can answer with a public address for the validation and a private one for the connection.
The custom resolver validates each answer, and the connection goes to the validated address. Redirects are
followed by hand so every hop is validated. Link-local addresses are refused, which covers the cloud
metadata address.

`PULSE_ALLOW_PRIVATE_TARGETS` exists for people who monitor their own network. It is off in every shipped
configuration.

## D6. One backend replica for live updates

Server sent events are delivered from memory in the process that handled the change. Two replicas would
send each update only to the browsers connected to one of them. The manifest sets `replicas: 1`. Moving
events to PostgreSQL LISTEN/NOTIFY is the fix if horizontal scale is ever needed.

## D7. Heartbeat rate limits per process

The ping endpoint limits each token and each client address with an in-process window. That is enough to
stop one client from flooding one pod, and the database work per ping is small. Login throttling is shared
through PostgreSQL because it protects accounts across replicas.

## D8. Content Security Policy allows inline styles (REVIEW)

Angular inserts component styles as `<style>` elements at runtime. A nonce scheme would need the server to
rewrite the index page for every response, so the policy allows inline styles. Scripts remain limited to the
web origin, which blocks the injection that matters most. Trusted Types are not enforced for the same
reason.

## D9. PostgreSQL 15 is the target (REVIEW)

The migration and the queries are written for 15. The shared cluster runs 15, so the CI service uses the same
major version. Features from later releases are not used.

## D10. Images are pinned by tag, not yet by digest (REVIEW)

The web image reuses the digest of the Node and nginx images that r16a-vault pins. The backend images use
`eclipse-temurin:25-jdk-alpine` and `eclipse-temurin:25-jre-alpine` by tag, because there was no way to read
their digests from this machine. Pin them with `docker buildx imagetools inspect` before the first production
deploy.

## D11. GitHub Actions pins

Every action is pinned to a commit SHA. Where r16a-vault already pins the same action, the same SHA is reused.
`actions/setup-java` was resolved on GitHub to the commit behind tag v6.3.0. kubeconform is downloaded with
its published SHA-256 checked before it runs.

## D12. Email through Resend, with a dev log sender

Resend is an HTTP API, so no SMTP server or relay is needed. Without a key, email channels refuse to save in
production. The dev profile logs that an email would have been sent, with the subject but not the recipients.

## D13. Telegram messages use HTML with every value escaped

Telegram's HTML mode is the least fragile option for bold labels. Every dynamic value, including monitor
names, goes through one escaping function, and the test suite covers the characters that matter.

## D14. Retention defaults

Raw results are kept for 30 days, hourly rollups for 400 days, outbox rows for 30 days. A year of uptime
history therefore fits in a few megabytes per monitor. Operators can change the numbers with environment
variables.

## D15. Unknown and foreign ids return 404

Returning 403 for another user's id would confirm that the id exists. Both cases return the same 404.

## D16. Angular with signals, zoneless and OnPush

No zone.js: the app has no timers or global event listeners that need patching, and zoneless change detection
makes the update path explicit. Every component is OnPush, and state lives in signals. The one exception is
the monitor form, which binds a plain draft object through template forms because it is edited in place.

## D17. Design tokens are shared with r16a-vault by copy

The token file is copied, not imported from a package, so Pulse does not depend on the other product's release
cycle. Pulse adds status and chart tokens. If the vault's base tokens change, copy them again and keep the status
block.

## D18. Integration tests are gated on a database

The end-to-end test class runs only when `PULSE_TEST_DATABASE_URL` is set. CI sets it against a throwaway
PostgreSQL 15 after running migrate. Locally the class is skipped, so `./mvnw verify` works without Docker.

## D19. Operator decisions that stay with the operator

Registration is off in the Kubernetes manifest, the private target flag is off everywhere, and the first account
must be created while registration is on. The operator decides whether to open registration for others.

## D20. Argon2 work is capped and gated (REVIEW)

Each Argon2 call uses 64 MiB, and every sign in and every password change runs one. Without a cap, a burst of
concurrent requests exhausts the heap. Two hashes may run at once, and a request that waits more than five seconds
for a slot gets 429. Two slots keep peak hashing memory near 128 MiB inside the 512 MiB container limit.

## D21. Stored credentials stay with the configured origin

Custom headers, bearer, API key and basic credentials, and the request body are sent only to hops on the same
scheme, host and port as the configured URL. A redirect to another host receives a bare request. This blocks a
redirect from forwarding the owner's token to a third party.

## D22. Login throttle keys are hashed

The throttle table holds SHA-256 hashes of the client address and of the lowercased username, not the values.
A username is low entropy, so the hash still lets someone with the table test a guessed name. Rows are pruned one
day after their window. A keyed hash would close that gap, but it needs another secret to protect, so it is not
used yet.

## D23. Account lockout is accepted as a trade-off (REVIEW)

Five failures lock an account for 15 minutes, and anyone can cause that lock. The single-operator deployment could
therefore be locked out for as long as an attacker keeps trying. The alternative is per-address limits alone,
which fail against a distributed attacker. OPERATING.md section 11 describes how the operator clears a lock.

## D24. Access logs mask the heartbeat token

The nginx access log writes the heartbeat path with the token replaced by `[token]`. Anyone who could read the
container logs could otherwise send pings for a monitor.

nginx's error log is different. Its messages include the raw client address, and they are not limited to the
anonymised network. Docker's rotation keeps about 30 MB of that. Setting a higher error level would hide
genuine faults, so the error log is kept and documented as the one place a full address can appear.

## D25. Live dashboard updates are throttled

Checks arrive several times a second, so each live event starts a two second reload window instead of restarting
one. Overlapping responses are cancelled, so an older answer cannot overwrite a newer one.

## D26. Folder updates are one transaction

A rename and a move in the same request commit together. Before this, a rejected move left the rename committed.

## Open items found in review

These were reviewed and are not fixed in this release. Each one needs a decision or a change before the service is
offered to anyone other than its operator.

- **Dashboard fan-out (high).** The overview runs about 11 queries per monitor, so a 200 monitor account costs about
  2,400 queries per load. The fix is to batch by monitor id. It was not made here because the batched SQL cannot
  be executed without PostgreSQL. Until then, keep monitor counts per account in the low hundreds.
- **No privacy notice.** The service has no policy text, cookie notice or data processor list. Write one before
  inviting other users.
- **No account deletion endpoint.** Erasure is a manual database operation for now (OPERATING.md section 11).
- **Stored response snippets.** Failed checks keep up to 1 KiB of the response body for 30 days. A page that
  returns personal data in an error body would store it.
- **Stored alert text.** Outbox rows keep the subject and body of each alert for 30 days.
- **Third party processors.** Alerts go to Telegram, and email goes to Resend, a US processor. Transfer terms
  apply before any EU use.
- **Header values and CR/LF.** Header names are validated, but values are not. Apache HttpCore is expected to refuse
  line breaks in values. That has not been confirmed by a test.
- **Revoked sessions keep a live stream.** An open event stream stays up to 30 minutes after its session is revoked.
- **No network policy.** The Kubernetes manifests have no NetworkPolicy. Any pod can reach the backend, and any pod
  can therefore set X-Forwarded-For. The per-account limit still holds.
- **Synchronous hashing in a transaction.** Registration and password changes hold a transaction, and in
  registration an advisory lock, while Argon2 runs. The gate above bounds the load but does not move the work out.

## D27. Request bodies are capped before parsing (REVIEW)

API requests above 256 KiB are refused with 413, and chunked bodies, which have no declared length, are refused too.
Jackson reads a whole body before validation runs, so without this cap one unauthenticated flood could fill the heap.
The web proxy already caps bodies at 64 KB, but Kubernetes routes `/api` past it, so the backend enforces the limit.
256 KiB leaves room for a monitor with its largest body and headers.

## D28. Changing a monitor's origin drops its stored credentials (REVIEW)

When a monitor's URL changes scheme, host or port, its stored bearer token, API key, basic password, custom
headers and body are discarded, and the edit must supply the secret again. Without this, an edit could send the
old token to a new host on the next check. This also applies to unsaved test runs that reuse a monitor's secrets.

## D29. Test and scan jobs run on ephemeral runners

Jobs that install dependencies and run their scripts use GitHub-hosted runners, which are discarded after each run.
Only the deploy job uses the self-hosted runner, because only it needs the cluster kubeconfig. Before this, every
job shared one host with that file.

## Open items from the pre-release pentest

Found by code and configuration review only. Nothing was run against a live host, and no scanner beyond `npm audit`
was run. Each item needs a decision or a change before outside use.

- **Resource caps (medium).** No limit on monitors per account. The on-demand check, test and channel test endpoints
  have no rate limit, and they skip the scheduler's concurrency cap. A timed out check keeps running. Email tests
  can send to arbitrary addresses through the operator's Resend key.
- **Stored response bodies (conflict).** Failed checks keep up to 1 KiB of the response body (SPEC section 3). CLAUDE.md says never to return a response body. The stored snippet is returned to the owner in check history,
  so this needs an explicit decision, not a quiet exception.
- **Query string secrets (low).** A key placed in a URL query string is stored in plain text in the monitor config and
  returned in the monitor response. Only headers and auth secrets are sealed.
- **Database TLS (low).** The datasource post-processor drops query parameters, so `sslmode` set on the URL is
  ignored. The database connection then uses the driver default.
- **Trusted proxies (low).** The cluster setting trusts 10/8, 172.16/12 and 192.168/16 for X-Forwarded-For. Any pod
  can therefore pick its address for the per-address limits. A NetworkPolicy is still missing.
- **Metadata addresses (low).** The blocklist lacks the Azure WireServer address, and NAT64 and 6to4 ranges are not
  refused. Relevant only on Azure or NAT64 networks.
- **Compose defaults (low).** Registration and the insecure cookie default to true in the compose file. The local
  setup needs them, but an operator who puts a proxy in front must change them.
- **First account bootstrap (low).** While the user table is empty, registration is open even when the flag is off.
- **HSTS on the API (low).** API responses from nginx do not carry the security header include.
- **Dev profile in production (low).** Nothing stops the dev profile from enabling API docs and logging email subjects.
- **Image digests and Maven lock (low).** Backend and Postgres images are pinned by tag, not digest. There is no Maven
  lockfile. `npm audit` on the lockfile found no high or critical production advisories and 7 moderate advisories in
  dev-only tooling.
- **Registry login (low).** The registry password is passed inside a shell script rather than an environment variable.
  The docker login is not removed at the end of the job.
- **Cookie Secure attribute (low).** The XSRF cookie does not set `Secure` explicitly. The library default is unverified.
- **Unverified in GitHub settings.** Branch protection on main and required reviewers on the Deploy environment are not
  visible from the repository. Set both before enabling automatic deploys.

## D30. A fixed encryption key in the dev profile (REVIEW)

`application-dev.properties` holds a fixed encryption key for the local database. The no-defaults rule in CLAUDE.md
covers production secrets, and this key is not one: it protects throwaway local data, and the production profile never
loads the file. Keeping it in the repository avoids a generated key that every developer must create by hand. A
developer who copies the dev profile into production would run with a known key, so production keeps requiring
PULSE_ENCRYPTION_KEY and never activates the dev profile.

The `.env` reader that loaded `backend/.env` in the dev profile is removed, because it was the only other source for
this value.

## D31. Two read-path fixes found by the design seed

The design pass seeded real data for the first time and loaded every signed-in screen. Two read paths failed.

- **Typed time bindings in dashboard, outbox and retention queries.** `DashboardService`, `OutboxWorker` and
  `RetentionJob` bound `Instant` values to JdbcClient without a type, the same fault fixed earlier in 17 bindings.
  They now bind through `Sql.ts` with `TIMESTAMP_WITH_TIMEZONE`. The overview endpoint returned 500 without this.
- **`Folder.channelIds` is an eager collection.** The controller maps the set after the read transaction has closed,
  so a lazy collection fails with LazyInitializationException. The set holds a few UUIDs per folder, so eager loading
  costs little. The alternative, mapping inside a transaction, would add a service method for one field.

Neither changes the API shape or the schema.

## D32. Overview direction: ledger (A)

Three overview directions were built on the seeded account (66 monitors, worst case) and captured in both themes
at 1440 and 390 px (`docs/design/directions/`). The overview was chosen by reading those captures and the
critique scores in `docs/design/REVIEW.md`, without a human review, as the brief asked.

- **A. Ledger** is chosen. It meets the brief's overview spec most closely: one grouped table with the required
  columns, worst-first folder groups, state-filter toggles, and about twenty rows visible at 1440 by 900. It suits
  Operate mode, where scanning comes first.
- **B. Board** was rejected. Its state tiles are the right idea and are kept as state filters. Its folder cards hide
  the uptime and latency detail the brief asks for, and the Edge card's status badge stretches into an oversized
  blob at 1440 px.
- **C. Triage** was rejected as the layout. Its "Needs attention" queue is the right idea and is kept for the
  incident strip. Its folder list is collapsed by default, so the operator cannot see all monitors at once.

The other two directions and the picker route are deleted. The ledger component stays in
`features/directions/` until the overview is rebuilt on the kit.

## D33. Live events: isolated sends, keep-alive, and client-gone handling

**Context.** Stack traces showed `EventBroadcaster.send` failing on dead clients, `GlobalExceptionHandler#unexpected`
writing a problem body into an event stream, and `SchedulerService.runScheduled` throwing through a broadcast. A
client that went away could break a check.

**Decision.**
- Every write to a client is wrapped. A failed write removes that client, completes its emitter with the error, and
  the other clients still receive the event.
- Broadcasts run on a virtual-thread executor, not on the thread that committed the change. A slow or dead client
  cannot hold up the scheduler or a request. Each broadcast still runs in one task, so one slow client delays only
  the other clients of the same event.
- Every emitter is removed on completion, timeout or error, and the registry is a concurrent collection.
- A keep-alive comment goes to every client every 25 seconds. It finds dead connections and keeps proxies from closing
  an idle stream. Emitters keep a 30 minute lifetime.
- `AsyncRequestNotUsableException` is logged at debug and writes nothing, because a client going away is normal.
- The generic exception handler writes no body when the response is committed or is an event stream. It still logs.
- The UI reconnects a stream the server closed for good, with a backoff up to 30 seconds. Each reconnect raises a
  `resync` event, so a page reloads data it may have missed while the stream was down.
- Overview reloads never cancel the request in flight. Cancelling starved the page when the overview took longer
  than the reload debounce (about 3.4 seconds against a 2 second debounce).

**Consequences.** A failed live update is logged at warn and never rolls back or fails a check. The integration test
(`LiveEventsIT`) needs `PULSE_TEST_DATABASE_URL`, like `ServerFlowsIT`. It has not been run in this environment, which
has no database. The unit test (`EventBroadcasterTest`) runs in every build.

## D34. Overview live updates: patch rows, coalesce reloads, quiet client disconnects

**Context.** The shell and the overview reloaded `/dashboard/overview` on every live event. With the seed (66
monitors, about 1 check per monitor per minute) that was about 21 overview requests a minute, each taking up to
3.4 seconds and about 76 KB. A client that left mid-response also logged an ERROR with a stack trace.

**Decision.**
- A monitor change carries its id, state, latency and check time. The overview patches that row, the state counts,
  and any folder whose worst state changed. No request is made. The folder rule is the backend's: the worst state
  anywhere below the folder.
- A monitor the page does not hold falls back to a reload.
- Sparklines and hour strips refresh at most every 30 seconds while monitors change, because they change with every
  check and the patch does not carry them.
- Incident and resync events reload the overview, at most once a second. The shell reloads on the same events.
  It does not reload on monitor checks, because it shows only open incidents and the folder tree.
- Client disconnects (`AsyncRequestNotUsableException`, `ClientAbortException`, and I/O errors whose cause chain
  reports a broken pipe, reset or abort) are handled in one place. They log at DEBUG without a stack trace and write
  no body.

**Consequences.** The live service now carries a payload for monitor changes. This is the one exception to the rule
that a live event says only that something changed. Its fields are an id, a state, a latency and a time, with no
secret. The web conventions say so. `ClientDisconnectIT` needs `PULSE_TEST_DATABASE_URL` and has not run here.
