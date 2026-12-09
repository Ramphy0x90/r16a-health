# QA log

## Where I stopped and what is next

Latest (2026-12-09, later): Docker Desktop is running, so the integration tests now run on Testcontainers.
Done: B8 (no more silent skips), B5 for the tests, the B1 red and green evidence, and zero ERROR lines in the
integration run. Not started: Phases 2 to 6, and Chrome checks beyond one page load.
Next, in order: (1) find the cause of the 30 s surefire exit delay and the 40 s `ClientDisconnectIT` run;
(2) a repository test for every SQL statement, on PostgreSQL 15 and 18; (3) the zero errors check that reads a
backend log file; (4) the frontend phases.

Earlier note (its Docker remarks are superseded by the above):

Session date: 2026-12-09. Scope of this session: Phase 0 (partly), the backend part of Phase 1
(Instant binding, client disconnects, client error statuses), and the test fixes needed to run the
integration tests against a real database. Nothing in Phases 2 to 6 has been started.

Next steps, in order:
1. Phase 0: the dev stack is not started from a clean state. Docker is not installed on this machine,
   so Testcontainers cannot run, and the database cannot be started from a compose volume. See "Environment".
2. Phase 1: SSE emitter callbacks (`onCompletion`, `onTimeout`, `onError`), per emitter send failure
   handling, the keepalive every 25 s, and the separate send executor are not done.
3. Phase 1: a repository test for every SQL statement is not written yet. Only the TLS result write,
   the client error statuses and the disconnect path have tests so far.
4. Phase 2 and later: nothing started. The e2e suite (`web/e2e/`) and the zero errors check
   do not exist yet.
5. Chrome verification (Phase 4) has not been run. No GIFs or screenshots exist for this session.

Uncommitted work: the working tree already had changes from someone else (see `git status` at the
start of the session). I edited `GlobalExceptionHandler.java` on top of those changes and did not
commit anything, so the existing work and my changes are still mixed in that file. Decide whether to
commit them together or split them before the next phase commit.

## Environment

- Java 25 and Maven wrapper work offline (`./mvnw -o`).
- Docker Desktop is running. `docker.exe` is not on the Git Bash or PowerShell PATH, but the engine pipe
  `\\.\pipe\docker_engine` answers, and Testcontainers uses that pipe. The compose stack `r16a-pulse` is up:
  `r16a-pulse-db-1` (postgres:15, healthy) on `127.0.0.1:5432`. The dev volume and dev data were not touched.
- Node is available.
  CI uses a throwaway `postgres:15` container. This session uses the PostgreSQL 15.20 server already running on
  `127.0.0.1:5432` (the same major version as prod).
- The integration tests run against the existing `pulse` database, through the `r16a_pulse_owner` role for the
  tests' migrate URL and the `r16a_pulse_app` role for the runtime URL. The owner role has no `CREATEDB`, so
  a separate `pulse_qa` database could not be made. Test users are created with random names, and the rows
  stay in the dev database. Recommended: create an empty `pulse_qa` database (superuser action) and point
  `PULSE_TEST_DATABASE_URL` at it.
- Two backend processes belong to the user and were **not** stopped: a dev run on port 8081 (IDE, `dev`
  profile, old build, so it does not have these fixes) and a jar run on port 8091. The jar in `target/` is
  locked by the 8091 process, so `./mvnw verify` fails at the `repackage` step. The integration tests were run
  with `./mvnw -o test-compile failsafe:integration-test failsafe:verify` instead.
- The environment variables used for the integration run (values not recorded here):
  `PULSE_TEST_DATABASE_URL`, `PULSE_MIGRATE_DATABASE_URL`, `PULSE_DATABASE_URL`, `PULSE_ENCRYPTION_KEY`,
  `PULSE_PUBLIC_URL=http://localhost:8081`, `PULSE_DEV_INSECURE_COOKIE=true`, `PULSE_REGISTRATION_ENABLED=true`.
- No backend log file exists at `backend/logs/dev.log`. The integration run's log is in the Maven output.

## Bug table

Status values: `fixed (backend)` means a red test went green and the unit suite still passes. Chrome
evidence is not recorded for any row.

| Id | Symptom | Root cause | Pattern grep | Fix | Test | Chrome evidence | Status |
|---|---|---|---|---|---|---|---|
| B1 | "Check now" on a TLS monitor returns 500 and the monitor stays PENDING. The log shows `Cannot cast an instance of java.time.Instant to type Types.TIMESTAMP_WITH_TIMEZONE`. | `CheckRecorder.insertResult` bound `tlsExpiresAt` (an Instant) with the timestamptz type and without `Sql.ts`. The earlier fix only covered `checked_at`. | See grep 1 | Wrapped the bind in `Sql.ts`. Also wrapped the same bug in `LoginThrottle` (`locked_until`) and `DashboardService` (`from`, `to` on incidents). | `CheckRecorderIT.aTlsResultWithAnExpiryIsStored` | none | fixed (backend). The running 8081 process predates the fix and must be restarted. |
| B2 | `GET /api/v1/monitors/not-a-uuid` returns 500. `GET /api/v1/monitors` (POST-only path) returns 500. | `GlobalExceptionHandler` has no case for `MethodArgumentTypeMismatchException` or `HttpRequestMethodNotSupportedException`, so both fall through to the generic handler. | `grep -rn "ExceptionHandler(" backend/src/main` | Added 400 and 405 handlers with generic messages. | `ClientErrorStatusIT.aMalformedIdIsABadRequestAndAWrongMethodIsNotAllowed` | none | fixed (backend) |
| B3 | A client that leaves during a large response logs an ERROR with a stack trace. | Spring wraps the socket error in `HttpMessageNotWritableException`, which reaches the generic handler, and the Windows message ("aborted by the software") did not match the substrings tested. The disconnect check only ran for direct `IOException`s. | `grep -rn "Broken pipe\|Connection reset" backend/src/main` | Case-insensitive peer-gone check that also matches the Windows wording, and the generic handler runs the same check before logging. | `ClientDisconnectIT.aClientThatLeavesDuringALargeResponseLogsNoError` | none | fixed (backend). SSE send isolation (Phase 1) is still open. |
| B4 | Integration tests returned 403 on register in `ServerFlowsIT`, `LiveEventsIT` and `ClientDisconnectIT`. | Their request helpers sent no `Origin` header while carrying cookies. The origin check rejects that. A browser always sends `Origin`. | `grep -rn "header(\"Content-Type\"" backend/src/test` | Added `Origin` to the three helpers. | the three classes above | none | fixed (test code) |
| B5 | `ServerFlowsIT` and the others could not register at all in a fresh environment. | `PULSE_REGISTRATION_ENABLED` defaults to false and the test setup does not set it. CI does not set it either (`.github/workflows/deploy.yaml`), so these tests would fail in CI. | n/a | Set in this session's environment only. | n/a | none | fixed (test code): `IntegrationTestBase` sets `pulse.registration-enabled` itself, so the tests no longer depend on CI variables. CI still needs a Docker daemon on the runner. Not verified in CI. |
| B6 | `LiveEventsIT` failed on "the register response names the user". | The test expected `"user":{"id":...}`, but the register response puts `id` at the top level. | n/a | Regex corrected. | `LiveEventsIT` | none | fixed (test code) |
| B7 | `ClientDisconnectIT` threw `StringIndexOutOfBoundsException`. | The test took 100 characters from an 84-character string. | n/a | `repeat(3)`. | `ClientDisconnectIT` | none | fixed (test code) |
| B8 | The last failsafe report shows `Skipped: 2` for `ServerFlowsIT`, so the suite passed without running. | The integration classes are guarded with `@EnabledIfEnvironmentVariable`, so a run with no database variable skips them silently. | `grep -rln EnabledIfEnvironmentVariable backend/src/test` | `IntegrationTestBase` starts a PostgreSQL 15 Testcontainer for every IT class and has no skip guard | `IntegrationTestBase`, the five IT classes | none | fixed (test code). Red: the run with no DB variable showed 6 skipped and BUILD SUCCESS. A first Testcontainers run failed with `PULSE_DATABASE_URL is required` because the datasource post processor runs before `@DynamicPropertySource`; the URLs are now system properties. Green: 6 of 6 run, 0 skipped. |
| B9 | The dev monitor "Check now" returns "target refused" for 127.0.0.1 on the 8081 process. | That process does not run with `pulse.allow-private-targets=true`. Not a code bug. | n/a | n/a | n/a | none | not a defect (environment) |

## Greps run

1. Unwrapped SQL parameters: `grep -rn "\.param(" backend/src/main --include=*.java | grep -v "Sql.ts("`.
   Time binds found: `CheckRecorder.java` (expires), `LoginThrottle.java` (locked),
   `DashboardService.java` (from, to). All four are fixed. Every other time bind already used `Sql.ts`.
2. Explicit timestamp types: `grep -rn "Types.TIMESTAMP_WITH_TIMEZONE" backend/src/main`. Each argument was
   checked against its type. Only the three above took an unwrapped Instant.
3. Exception handlers: `grep -rn "ExceptionHandler(" backend/src/main`. Covered: ApiException,
   validation, unreadable body, not found, denied, secret, disconnect, generic. Missing and now added:
   path type mismatch, wrong method.
4. Request helpers in tests: `grep -rn "header(\"Content-Type\"" backend/src/test`. Three helpers were missing `Origin`.
5. Silent skips: `grep -rln EnabledIfEnvironmentVariable backend/src/test`. Five classes. Open as B8.

## Verification log

Backend only. No browser checks were run in this session.

| Flow | Width | Sidebar | Expected | Observed | Evidence | Result |
|---|---|---|---|---|---|---|
| TLS monitor "Check now" (API, dev 8081, old build) | n/a | n/a | Result stored, monitor not PENDING | 500, monitor PENDING | `curl` output in session | fail (old build, fixed in code) |
| TLS result stored (integration, real PostgreSQL 15) | n/a | n/a | One TLS result with an expiry | Before the fix: `PSQLException` Instant bind. After: passes | `CheckRecorderIT` run logs | pass (backend) |
| Malformed id and wrong method (integration) | n/a | n/a | 400 and 405 | Before: 500 and 500. After: 400 and 405 | `ClientErrorStatusIT` run logs | pass (backend) |
| Client disconnect during large response (integration) | n/a | n/a | No ERROR log line | Before: one ERROR with `HttpMessageNotWritableException`. After: none | `ClientDisconnectIT` run logs | pass (backend) |
| Ownership, foreign id (API, dev 8081) | n/a | n/a | 404 | 404 | `curl` output | pass (backend, old build) |
| Unauthenticated request (API) | n/a | n/a | 401 | 401 | `curl` output | pass |
| Integration suite on Testcontainers PostgreSQL 15 (failsafe) | n/a | n/a | 6 run, 0 skipped, 0 failed | Before: 6 skipped, BUILD SUCCESS. After: 6 pass. 0 ERROR lines in the run output | `backend/target/failsafe-reports`, run output in the session scratchpad | pass (backend) |
| `CheckRecorderIT` red check (B1) | n/a | n/a | Fails on the HEAD `CheckRecorder` | `PSQLException: Cannot cast an instance of java.time.Instant to type Types.TIMESTAMP_WITH_TIMEZONE`. Working-tree file restored and compared byte for byte | scratchpad `red1.log` | red, then green |
| Unit suite (surefire) | n/a | n/a | 28 run, 0 failed | 28 run, 0 failed, 0 skipped | scratchpad `unit.log` | pass (backend) |
| Chrome: overview at `http://localhost:4200/` (single load) | default window | expanded | Page renders, console clean | Renders with the dev data. Console has only Vite and dev-mode messages | not saved to `docs/qa/` | pass for the load only. Widths and flows not checked |

Full integration run after all fixes (failsafe, real PostgreSQL 15.20, owner and app roles):
`CheckRecorderIT` 1, `ClientErrorStatusIT` 1, `ClientDisconnectIT` 1, `LiveEventsIT` 1, `ServerFlowsIT` 2.
Total 6 run, 0 skipped, 0 failed. The backend log contains 0 lines with level ERROR.

Unit suite after all fixes: `./mvnw -o test`, 28 run, 0 failed, 0 skipped.

## Test counts

- Before this session: unit 28. Integration: `ServerFlowsIT` 2, all skipped in the last recorded run.
  The other integration classes were not run.
- After: unit 28. Integration: 6 run, 6 pass, 0 skipped.
- New tests: `CheckRecorderIT`, `ClientErrorStatusIT`.
- Tests deleted for mocking: none. No existing test mocks a repository, the database or an HTTP route.
- Tests deleted, skipped or weakened: none.

## Not verified and known issues

Not verified:
- The TLS "Check now" path on the running dev process (8081). That process predates the fix. Restart it,
  then repeat the `curl` check. Until then, B1 is verified only by the integration test.
- The "monitors stay Pending" symptom on a real HTTP monitor with the worker running. The HTTP monitor did
  get checked during this session, but the check was refused by the private-target guard, so the success path was not exercised.
- Anything in the browser: no Chrome checks, no GIFs, no console or network checks, no layout measurements.
- The prod-like compose build, Kubernetes manifests (`kubeconform`), and both Docker builds. Docker Desktop is running, but the prod-like compose build, kubeconform and the Docker image builds have not been run.
- Surefire reports the test JVM needed 30 s to exit after finishing, and `ClientDisconnectIT` takes about 40 s.
  Cause not found yet.
- PostgreSQL 18 (dev). Only 15.20 was used.
- The SQL statements that do not run in these tests. Only the ones touched above were exercised.

Known issues still open:
1. B5: CI does not set `PULSE_REGISTRATION_ENABLED`, so the user-based integration tests would fail in CI.
2. B8: the integration classes skip silently when the database variable is missing.
3. SSE emitter callbacks, keepalive and the separate send executor (Phase 1) are not implemented.
4. The repository-level tests for every SQL statement are not written.
5. Phases 2 to 5 (frontend) and the e2e suite (Phase 3) have not been started.
6. The uncommitted work in `GlobalExceptionHandler.java` and other files is mixed with this session's edits.

What a human should check on a real phone: not started. Nothing in the mobile layout has been changed or checked.
