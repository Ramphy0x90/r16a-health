# Web conventions

- Standalone components only. Every component is `ChangeDetectionStrategy.OnPush`.
- State lives in signals. Derived values are `computed`. Use `effect` only to react to an outside change, and
  read untracked inside it when it loads data.
- Zoneless. Do not add zone.js or code that depends on it.
- Pages load their own data. The live service only says that something changed, so a page reloads when its
  kind of event arrives.
- Use the design tokens and the classes in `src/styles.css`. Do not add colours to a component's styles.
- Each state shows its word as well as its colour. Each icon-only control has an accessible name.
- Run `npm run format` before a commit. `npm run format:check`, `typecheck`, `lint` and `test` must pass.
