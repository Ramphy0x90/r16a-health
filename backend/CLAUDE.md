# Backend conventions

- Package by feature: `monitor`, `check`, `schedule`, `incident`, `notification`, `maintenance`, `heartbeat`,
  `dashboard`, `auth`, `user`, `folder`, `events`, `retention`, `common`. Keep a feature's HTTP, service and
  repository code together.
- Controllers only translate requests. Services own rules and transactions. Repositories and JdbcClient own SQL.
- Results and queries that aggregate use JdbcClient. Configuration entities use JPA.
- Every write that changes a monitor's state goes through `CheckRecorder`, so the state, the result, the incident
  and the alert commit together.
- Do not call a `@Transactional` method on `this`. The proxy is skipped. Use `TransactionTemplate` instead.
- Check code never runs inside a database transaction. Only the claim and the result write do.
- Jackson is version 3: `tools.jackson.databind.ObjectMapper`, and its reads and writes throw unchecked exceptions.
- Migrations are additive. Add `V2__...sql` rather than editing `V1__init.sql` once it has shipped.
- Run `./mvnw -q -DskipTests compile` before a commit, and `./mvnw verify` before a pull request.
