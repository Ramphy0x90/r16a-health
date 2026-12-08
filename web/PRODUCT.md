# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

Developers and homelab operators. The owner is a Java and Angular engineer who runs a Proxmox and
Kubernetes homelab. They are technical, check the dashboard briefly and often, and react to alerts that
may arrive at night. **(inferred)** One operator per account is the common case.

## Product Purpose

Pulse watches the services an operator runs and says, at a glance, what is broken, since when, and why.
It then lets the operator act: pause a monitor, check it now, or open the incident. Configuring monitors
is rarer but must not trip anyone up. Success means the operator knows within seconds whether anything
needs them, and can tell a real outage from a maintenance window or a paused check.

## Positioning

A self-hosted monitor that keeps every credential it stores sealed under one encryption key, runs on a
single PostgreSQL database, and sends alerts to Telegram or email. A hosted service cannot truthfully copy
the sealing or the self-hosting. **(inferred)** The product speaks to operators who would rather run a
monitor than trust one.

## Operating Context

- Runs as a compose stack on one machine, or as Kubernetes workloads behind Traefik with a shared PostgreSQL.
- Monitors: HTTP, TCP, TLS certificate expiry, and push or pull heartbeats for jobs.
- Alerts go to Telegram (BotFather bot and chat id) or email. Maintenance windows silence a folder.
- The operator watches the overview in a browser, and sometimes on a phone after an alert.

## Capabilities and Constraints

- Monitor types: HTTP, TCP, TLS, HEARTBEAT. States shown: UP, DOWN, DEGRADED, PENDING, PAUSED, MAINTENANCE.
- Folders nest one level in the seed, and the API allows deeper trees.
- Live updates arrive over server-sent events. A page reloads its own data when its kind of event arrives.
- Stored check errors are capped at 300 characters by the backend, so the UI never shows more.
- Content Security Policy with no inline scripts or styles, Trusted Types, no CDN assets, self-hosted fonts.
- Angular 22, standalone components, signals, zoneless. Colours come from `packages/design-tokens/tokens.css`.
- **Undecided:** whether the overview should show more than a day of history without a longer retention.

## Brand Commitments

- The name Pulse and its mark, a green rounded square with a heartbeat line.
- The emerald brand hues and the green-tinted neutrals in `packages/design-tokens/tokens.css`.
- Inter for text and JetBrains Mono for targets, identifiers and numbers.

## Evidence on Hand

- A dev seed (`web/scripts/seed-design-data.mjs`) that builds 25 monitors, or 66 with `--worst-case`.
- Baseline and direction captures in `docs/design/`, and the critique and audit in `docs/design/REVIEW.md`.
- No customers, testimonials, case studies or press exist. Future work must not invent any of them.

## Product Principles

- Problems first. Whatever is broken, and since when, is the first thing on every screen.
- Calm when healthy. A quiet "All systems operational" beats an alarm-coloured zero.
- Every state has a word as well as a colour, so the state reads without colour.
- Destructive or silencing actions ask first and name what they affect.
- Dense where the operator scans, spacious where the operator decides.

## Accessibility & Inclusion

WCAG 2.2 AA. State is never shown by colour alone. Full keyboard use, visible focus, and targets of at least
44 px on touch screens. Usable from 360 px wide, because checking on a phone after an alert is a key flow.
Reduced motion is respected.

## Themes

Light and dark follow the system setting. No toggle. **(inferred)** The sidebar offers a theme switch,
which the brief asks for, so the setting may gain a manual override.
