# Product: Pulse

Source: the UI/UX brief for this pass. Items marked **(inferred)** were not stated in the brief and are open to change.

## Users

Developers and homelab operators. The owner is a Java and Angular engineer who runs a Proxmox and
Kubernetes homelab. They are technical, check the dashboard briefly and often, and react to alerts
that may arrive at night. **(inferred)** One operator per account is the common case.

## Purpose

Show, at a glance, what is broken, since when, and why, then let the operator act: pause, check now,
open the incident. Configuring monitors is rarer but must not trip anyone up.

## Tone

Calm, precise, quiet. A good monitoring tool is boring when everything is fine and unmistakable when
something is not. No decoration, no marketing feel.

## Accessibility

WCAG 2.2 AA. State is never shown by colour alone: every state has a word, and the state colours are
paired with an icon and a label. Full keyboard use. Reduced motion respected. Usable from 360 px wide,
because checking on a phone after an alert is a key flow.

## Mode

Operate. Scanability, consistency and native expectations come before expression.

## Visual authority

The r16a-vault token set in `../packages/design-tokens/tokens.css`, with status and chart tokens added.
The brand stays: emerald, mint and neutral HSL scales, Inter and JetBrains Mono, the radii and the
spacing scale. Refine how they are used. Do not replace the palette.

## Themes

Light and dark follow the system setting. No toggle. **(inferred)**

## Constraints

- Content Security Policy with no inline scripts and no CDN assets. Fonts are self-hosted.
- No new UI or chart libraries.
- Out of scope for the UI: public status pages, team accounts, billing.
