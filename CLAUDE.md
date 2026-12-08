# Pulse: conventions for contributors and agents

Read docs/SPEC.md before a change to behaviour, and docs/DECISIONS.md before a change to a decision. If a change
contradicts either, update the document in the same change.

## Layout and commands

- `backend/`: Spring Boot 4.2, Java 25. `./mvnw verify` runs unit tests, and the end to end class needs
  `PULSE_TEST_DATABASE_URL`. See backend/CLAUDE.md.
- `web/`: Angular 22 workspace root is the repository root. `npm run typecheck && npm run lint && npm test`.
  See web/CLAUDE.md.
- `deploy/`: compose and Kubernetes. Validate manifests with kubeconform in strict mode. See deploy/CLAUDE.md.

## Rules that apply everywhere

- Never log, return, or place in an error message a secret, a token, a password, a cookie, a bot token, an API key,
  a recipient address, or a request or response body. Name the field instead of printing its value.
- Every query on user owned data is scoped by the signed in user id. A foreign id returns 404, the same as a missing
  id. Never return 403 for a resource that belongs to someone else.
- Secrets never have defaults. A missing secret stops the server from starting, and an example value counts as missing.
- Do not implement cryptographic primitives. Use the encoder Spring Security provides and the `SecretBox` wrapper.
- Comments explain behaviour, intent, invariants, and the non obvious why. Do not restate the code. Do not use a colon
  or an em dash inside a comment sentence. Write a short sentence instead.
- Commit and push only when asked. Do not reset, rebase or stash someone else's work.

## Design

- Colours come from `packages/design-tokens/tokens.css` only. Do not add hex values to components.
- Each state shows its word as well as its colour.
- Contrast pairings are listed in docs/SPEC.md section 10.2. Measure again when a lightness changes.

## Agents and skills

`.claude/agents` and `.claude/skills` were installed from r16a-ai-skills-and-agents. Use `/review` before calling a change
done, and `pentester` for an authorised review of code and configuration.
