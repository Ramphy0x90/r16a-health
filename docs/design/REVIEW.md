# Design review: Pulse

## Where this stopped, and the next step (latest first)

- **Live overview requests (D34), measured on the seed, 60 to 90 second windows, one signed-in tab:**
  - Before: 20.7 overview requests per minute (31 in 90 s). Each monitor check reloaded the shell and the overview.
  - After: 1 request in 60 s, against 60 monitor events in the same window. Only the 30 second series refresh remains.
  - Measured with 66 monitors. The brief asked for 25, and this seed has no way to set the count. Expect the same
    shape with fewer rows, but the number is not measured at 25.
  - Backend: `ClientDisconnectIT` is written and compiles. It has not run, because this environment has no database.
- **Stopped after:** pre-Phase-2 fixes and the Phase 2 direction choice. Commits: `ecc5a2d design: pre-phase 2 fixes`, `4d5c84d design: phase 2 direction chosen (ledger)`.
- **Done since the last update:**
  - `/impeccable doctor`: one finding, `product-schema-legacy` (route). Its fix is `init`, an interview, so it is not run. Needs you.
  - Lock file regenerated with the pinned npm 11.19.1. The diff against the original commit is only the Playwright entries.
  - Critiques A and B and the audit saved to `web/.impeccable/` (critique and audit folders).
  - Inline `style=` attributes replaced with token utility classes (`styles.css`).
  - Confirm dialog (`shared/confirm-dialog.ts`, native `<dialog>`) before deleting a channel and before rotating a heartbeat token.
  - Rendered contrast measured on the signed-in overview, both themes (`docs/design/contrast.json`). Every text pair passes 4.5:1.
  - Worst-case seed run: 66 monitors in 5 folders. Name capped at 120 characters by the backend column. Stored check errors are capped at 300 characters by the backend (`CheckOutcome.truncate`), so the seed's 2,000-character body is truncated before display. Flag to check on the phone.
  - Signed-in critique (Assessment B, Chrome): the Chrome tab stopped responding after three calls (`Page.captureScreenshot` timed out), so I used the Playwright fallback. Detector findings, all real, on the signed-in pages:
    - overview: the state counts (`3 down`, `1 degraded`, `53 up`, `7 in maintenance`, `1 paused`) are covered by the search input and the state select (negative margin on `.filters`, dashboard.ts). Confirmed the audit's F6.
    - overview: the page `h1` is covered by overlapping text, a second text-occlusion finding on the same screen.
    - maintenance: the notice ends with a one-word straggler line ("days.").
    - create monitor: the channels fieldset is a card inside a card.
  - Direction captures for A, B and C are in `docs/design/directions/`. Ledger (A) chosen, recorded in DECISIONS D32. B and C deleted, and the picker route is gone.
- **Still to do, not started:** the app shell (sidebar at 1440 px with the 248/64 px rail, tablet overlay, mobile drawer with focus trap and swipe), the component kit under `shared/ui/` and the `/_ui` gallery, Phase 3 screens (monitor detail, create/edit, folder view, incidents, channels, maintenance, settings, login), Phase 4 motion and mobile checks, Phase 5 final polish, `learn-taste`, `DESIGN.md`, and the CDK decision (CDK is not installed yet).
- **Known gaps:** Chrome browser tool unresponsive, so the Chrome-based signed-in critique was replaced by the Playwright overlay (`web/scripts/critique-overlay.mjs`, results in the scratchpad). The rejected directions' critiques were not run. The critique in Chrome still needs redoing once the browser recovers.
- **Next step:** build the shell first, on the ledger overview, then the kit, then the screens in Phase 3 order. Commit after each phase.

## Earlier status

- **Done:** Phase 0 (committed `584344b design: phase 0 baseline cleanup`). Phase 1 data and baseline: seed extended to 25 monitors, 4 folders (one nested), Telegram and email channels, three resolved incidents plus open incidents, DEGRADED, PAUSED, maintenance, a late push heartbeat, and a TLS certificate that expires in 5 days. Baseline screenshots in `docs/design/before/` (60 files). Impeccable critique (Assessment A and B) and audit recorded below.
- **Not done:** Phase 2 (three prototype directions, dev-only picker, component kit, shell). It has not been started. This is the approval stop in the brief.
- **Next step:** build the three directions with `/emil:prototype` on the seeded data, screenshot each in both themes at 1440 and 390 px, score each with `/impeccable critique`, and then stop for approval.
- **Known gaps in Phase 1:** the `--worst-case` run has not been executed (the flag exists, untested). Critiques were not persisted to `.impeccable/` (no snapshot written). The authenticated screens were not scanned in a browser (Assessment B).

## Seed state at capture

- `npm run seed` ran with the new script. It reports 25 monitors in 4 folders. The timeline runs about nine minutes from the start of the seed, so the flaky upstream's three resolved incidents appear after it finishes.
- Open incidents at capture: **Admin panel** (HTTP 500) and **Dyndns sync** (late push heartbeat). The brief asked for one open incident. Both are open because both are failing by design, and I chose to keep both rather than hide one. Decision to look at first.
- The TLS monitor (Legacy TLS) is DOWN because the self-signed certificate is untrusted; its 5-day expiry is shown in the TLS panel.
- Overview states on screen: Down, Degraded (Search latency), Up, Paused (Cache health), Maintenance (Homelab), Pending (Legacy TLS before its first check).

## Phase 1: baseline screenshots

Captured with `npm run screenshots -- before`: 60 PNGs in `docs/design/before/` (guest and signed-in screens, light and dark, 1440 and 390 px).

Paths used in this review:
- Overview: `docs/design/before/overview-light-1440.png`, `overview-light-390.png`, `overview-dark-1440.png`
- Monitor detail: `docs/design/before/monitor-http-down-light-1440.png`, `monitor-http-down-dark-1440.png`, `monitor-http-down-light-390.png`
- Create monitor: `docs/design/before/monitor-new-light-1440.png`, `monitor-new-dark-1440.png`, `monitor-new-light-390.png`
- Channels: `docs/design/before/channels-light-1440.png`, `channels-dark-1440.png`, `channels-light-390.png`

## Impeccable critique, Assessment A (design review)

Run by a sub-agent that did not run the detector. Output below is the agent's report, verbatim in content.

Method: single-agent Assessment A (sub-agent)

### Screen 1: Overview (dashboard)

Design specificity verdict: Partly specific. The hour strip and folder roll-up badges carry the product's voice. The search/select row, panel cards and tables would sit unchanged in Uptime Kuma or any status dashboard.

Heuristics (0-4):
1. Visibility of status: 3. Next point: no last-refresh timestamp; "Live" label has no state. F4, F5, F14 -> 4.
2. Match real world: 3. Next point: "seed-design" label and "Not in a folder" copy need context. F8, F15 -> 4.
3. User control: 2. Next point: incident row cannot be opened. F10 -> 3.
4. Consistency: 2. Next point: counts line is text while other states are pills; headers misalign with values. F2, F11 -> 3.
5. Error prevention: 3. Add folder disabled until named, maxlength 80, debounced search. Next point needs guard on "0 ms" and Maintenance masking (F4, F13).
6. Recognition: 3. Next point: counts act as filters. F7 -> 4.
7. Flexibility: 1. Search and one select only; no keyboard route to a row, no bulk pause.
8. Minimalism: 2. Next point: F1, F6 -> 3.
9. Error recovery: 2. Error alert has no retry. F15 -> 3.
10. Help: 2. Empty-state copy is good. Next point: legend for 24-hour strip. F12 -> 3.

Total: 23/40, Acceptable.

Cognitive load: 3 checklist failures (chunking: up to 8 rows per panel, 6 columns each; single focus: incidents, seven folders and filters compete; progressive disclosure: everything always expanded). Moderate. Decision points over 4 options: state filter opens with 7 options.

Emotional journey: Peak at top (red counts, Open incidents) gives immediate location. Valley: scanning 40+ rows on a phone. Valley: at 390 px the top bar and table fight for width. End: bare "New folder name" form under everything reads as an afterthought.

Strengths:
- Incidents sorted above folders, so "what is broken" is first.
- Folder panels carry an aggregate state badge with word and dot.
- Monitor rows use tabular numerals and a relative Checked column.

Findings:
- F1 P1 H8. dashboard.ts template; styles.css 221-233; monitor-table.ts 14-46. At 390 px the six-column table has no horizontal scroll container; names wrap to three lines, header splits "Uptime 24 / h", strip is squeezed. Fix: wrap table in overflow-x:auto under 640 px, or fold uptime into the name meta line and drop the strip below 640 px.
- F2 P1 H4. styles.css 102-113 and 526-533. At 390 px nav wraps to a second row, "Sign out" orphaned, "Channels" runs to the edge. Fix: below 640 px collapse nav into a menu button, or scroll the nav inside the bar and keep Sign out on row one.
- F3 P1 H6. hour-strip.ts 14-17; styles.css 463-489. Strip carries state by colour alone; the word is only in a hover-only title tooltip. PRODUCT.md forbids colour-only state. Fix: visually hidden hour list or focusable per-cell control, plus visible legend.
- F4 P1 H1. monitor-table.ts 39. `lastLatencyMs === null ? '–' : ...` shows "0 ms" for Replica (closed port), which is Down, and "1 ms" for Pi-hole. Fix: show "–" when the last check failed, or return null from the API for failed TCP connects.
- F5 P2 H1. hour-strip.ts 45-50. Summary counts DOWN only, so degraded hours are absent from the text alternative. Fix: count and name degraded hours.
- F6 P2 H8. dashboard.ts 166-168. Negative margin pulls search/select into the counts line; "3 down" touches the input border. Fix: remove the negative margin, add a bottom gap of --space-3.
- F7 P2 H6. dashboard.ts 41-48. Counts are inert text. Fix: make each count a toggle button setting stateFilter, with aria-pressed.
- F8 P2 H2. dashboard.ts 113. Empty folder says "Nothing here matches the filters." with no filter set. Fix: "No monitors in this folder yet" when no filter is active.
- F9 P2 H6. dashboard.ts 136-147. Add folder sits below every panel, unlabelled, greyed when disabled. Fix: move to page-head actions beside New monitor.
- F10 P2 H3. dashboard.ts 92-100. Incident rows link to the monitor, not the incident; PRODUCT.md says "open the incident". Fix: link Since or Cause to the incident detail.
- F11 P3 H4. dashboard.ts 86-97. Since header left-aligned, values right-aligned num. Fix: add num class to th.
- F12 P3 H10. dashboard.ts 77-148. No legend for strip or uptime colours. Fix: one-line key under "Last 24 hours".
- F13 P2 H1. monitor-table.ts 1-46, Maintenance folder. Pi-hole in Maintenance shows 0.00% and a red final cell; the badge masks an outage. May be deliberate. Fix: decide and document; surface the outage in incidents if intended.
- F14 P2 H1. monitor-table.ts 23, 42 (hide-narrow). Checked column hidden below 640 px removes freshness exactly when the operator checks from a phone. Fix: show relative time in the name cell meta line on narrow screens.
- F15 P3 H9. dashboard.ts 36-38. Load error has no retry. Fix: "Try again" button calling load().

Persona red flags:
- Alex: no keyboard route from search to a row, no shortcut for New monitor (F7); state filter opens with 7 options.
- Sam: strip state is colour and hover-title only (F3, hour-strip.ts 17); summary omits degraded hours (F5).
- Casey: monitor table overflows and top bar wraps (F1, F2); New folder and Add folder at the bottom (F9).
- Project persona, night-alert operator: "0 ms" next to Down (F4); cannot open an incident (F10); Pi-hole Maintenance row may hide a real outage (F13).

Minor observations:
- Top bar shows "Live" with no state and an unexplained "seed-design" label.
- Contrast pairings were not measured in this pass.
- Flaky upstream appears in incidents and in Edge; correct, but worth a visual link.

Questions:
- What if the incidents panel were the whole top screen on a phone and folders sat behind a tap?
- Does a homelab operator need seven folders on one page, or only the folders with a problem?
- What would this page say in one sentence at 2 a.m.?

### Screen 2: Monitor detail (Admin panel, HTTP down)

Design specificity verdict: Generic. Header with badge, action row, About, Uptime, Response time, Incidents, Recent checks is the standard monitor layout. The ping-URL block is product-specific but absent from this HTTP screen.

Heuristics (0-4):
1. Visibility of status: 3. Banner, "since 1 min ago", notices and "Last checked" are clear. Next point: chart must not contradict state. F1 -> 4.
2. Match real world: 2. "assertion: status", "Detail: status", "Open, 1 min", lowercase "down". F3 -> 3.
3. User control: 3. Two-step delete with "Keep it". Next point: rotate token needs the same exit. F5 -> 4.
4. Consistency: 2. Headers misalign across tables; Edit is an anchor styled as a button. F4, F8 -> 3.
5. Error prevention: 3. Delete two-step; buttons disable while busy. Rotate has no confirm. F5 -> 4.
6. Recognition: 3. All actions visible. Next point: labelled chart with time ticks. F7 -> 4.
7. Flexibility: 2. No shortcut for Check now or Pause.
8. Minimalism: 2. Same error sentence three times. F2, F8 -> 3.
9. Error recovery: 2. Errors shown in place, no next step. F15 -> 3.
10. Help: 2. Ping-URL help good; assertion names unexplained. F3 -> 3.

Total: 24/40, Acceptable.

Cognitive load: 2-3 failures (progressive disclosure: uptime, history, checks always expanded; chunking: five header actions; memory bridge: cause matched across three panels). Moderate. Decision point over 4 options: header action row has 5 buttons.

Emotional journey: Peak: red banner directly under header. Valley: chart falls to near zero after outage, reads as recovery. Valley: Recent checks ends in "down / 500 / status" with no next step. End: no next action offered.

Strengths:
- Status stated three times (badge, "since", red banner); colour always paired with a word.
- Two-step delete with "Keep it" exit; no modal.
- Copy failure falls back to "Copy failed. Select the URL and copy it by hand."

Findings:
- F1 P1 H1. monitor-detail.ts 430; latency-chart.ts 111-118. `p.latencyMs ?? p.avgMs` feeds failed 500 checks (4-84 ms) into the latency line; the line drops to ~0 at outage start. Fix: pass check status per point; draw DOWN samples as a red marker or broken gap labelled "down".
- F2 P2 H8. monitor-detail.ts 96-103, 216, 247. Same cause appears in banner, incidents row, and check Detail. Fix: keep cause in banner; link incidents row to it; show check detail once.
- F3 P2 H2. monitor-detail.ts 100, 247. "(assertion: status)" and Detail "status" are internal keys. Fix: "Status code 500 was not in 200-299", shown in Detail.
- F4 P2 H4. monitor-detail.ts 200-203 and 208-209; 233 and 243. Headers Opened/Duration/When left-aligned while td cells are num right-aligned. Fix: add num class to matching th.
- F5 P1 H5. monitor-detail.ts 384-388. Rotate token runs immediately and invalidates the old ping URL, so the job silently stops reporting. Fix: confirm step like Delete stating the old URL stops working now.
- F6 P2 H1. monitor-detail.ts 96-103. Banner is role=status (polite); page error is role=alert. A down cause on load may not be announced. Fix: announce newly-down state through the live region.
- F7 P2 H6. latency-chart.ts 21-36. Only "100 ms" and "0 ms" labels; no time ticks; no per-point read. Fix: time ticks and an accessible data list or focusable points.
- F8 P2 H4. monitor-detail.ts 68-89. Delete is a ghost next to Duplicate; destructive and configuration actions look alike. Fix: group Check now and Pause as primary, Edit and Duplicate as secondary, Delete separate with danger styling.
- F9 P2 H5. monitor-detail.ts 157-166. 0.00% over 7 and 30 days for a monitor that existed for minutes. May be seed data. Fix: "n/a, monitored for 4 min" when history is shorter than the window.
- F10 P3 H8. styles.css 494 (break-all on .code). Target breaks mid-word at 390 px ("fai" / "l"). Fix: break only at slashes or use overflow-wrap on a wrapper.
- F11 P2 H8. monitor-detail.ts 68-89 at 390. Action row wraps; Duplicate and Delete orphaned on row two. Fix: two-row layout or a More menu for Duplicate and Delete.
- F12 P3 H4. monitor-detail.ts 105-107. Edit is an anchor styled as btn. Fix: consistent control role.
- F13 P3 H10. monitor-detail.ts 173-185 at 390. Range group drops under the heading. Fix: place under heading at narrow widths.
- F14 P3 H1. monitor-detail.ts 116. "Dec 8, 03:07 PM" has no time zone. Fix: append zone.
- F15 P2 H9. monitor-detail.ts 380-385, 96-103. Failed Check now shows "Check 500: ..." with no next step; load failure shows raw API message. Fix: one-line next step for common causes.

Persona red flags:
- Sam: chart state is colour only (F1, F7); no text route to chart data.
- Jordan: "assertion: status" and "Detail: status" (F3).
- Casey: action row wraps with Delete detached (F11); target URL breaks mid-word (F10).
- Riley: Rotate token breaks a live job with one click (F5); Duplicate and Delete adjacent (F8).
- Project persona, night-alert operator: chart shows recovery during outage (F1); cause repeats three times (F2).

Minor observations:
- Page title is monitor name only; tabs with several monitors cannot be told apart by state.
- Dark mode active range button near-white differs from light-mode primary.
- Contrast not measured.

Questions:
- Should a 500 ever appear as "latency"?
- Is token rotation routine or incident-grade, and does the UI treat it so?
- What if the page answered "what do I do now?" before showing 30-day uptime?

### Screen 3: Create monitor (new monitor form)

Design specificity verdict: Interchangeable. Four cards, label-above-field grids, checkbox list and disabled primary could be any SaaS settings form. Only the helper copy carries product voice.

Heuristics (0-4):
1. Visibility of status: 2. Disabled Create button gives no reason. F1 -> 3.
2. Match real world: 3. "Failures before DOWN" and "Successes before UP" match the operator's model. F4, F5 -> 4.
3. User control: 2. Cancel top-right, submit bottom, no sticky save. F10 -> 3.
4. Consistency: 2. Timeout in ms, grace and interval in minutes. F6 -> 3.
5. Error prevention: 2. Default URL "https://" invalid on load; type locked on edit with no reason; TLS days free text. F1, F2, F3 -> 3.
6. Recognition: 3. Labels visible, helper text covers most fields. F9 -> 4.
7. Flexibility: 1. No save shortcut, no copy-from-existing (Duplicate only on detail).
8. Minimalism: 2. About 24 fields in one scroll; "When to alert" has eight. F7 -> 3.
9. Error recovery: 2. Values survive failed save; raw API message. F12 -> 3.
10. Help: 2. Helper text good; no cron or expected-status syntax help beyond one example. F8 -> 3.

Total: 21/40, Acceptable.

Cognitive load: 4 failures (single focus; chunking; one thing at a time; minimal choices). High. Decision point over 4 options: Method select with 7 options.

Emotional journey: Anxiety at top: empty form, no guidance on Name. Valley: greyed Create button with no reason. Valley: scroll 24 fields on a phone. No peak shown (success redirect not captured).

Strengths:
- Helper text at point of entry: "Stored encrypted. It is never shown again."; "Leave blank to keep the stored value."
- Conditional sections hide non-applicable fields.
- "Show next run times" lets operator check cron before saving.

Findings:
- F1 P1 H5. monitor-form.ts 421, 425. Create and Test disabled by !f.valid with no message naming the invalid field. Fix: keep enabled; on submit list invalid fields with links, or announce via aria-describedby.
- F2 P2 H5. monitor-form.ts 67. URL defaults to "https://" (invalid) so form starts disabled. Fix: empty field with placeholder.
- F3 P2 H5. monitor-form.ts 385 and parsing near 600-603. "Warn at (days before expiry)" is free text; invalid entries like "30;14" silently dropped by parseInt filter. Fix: numeric chips or validated text with an error naming the bad entry.
- F4 P2 H2. monitor-form.ts 280-291, helper line 288. Interval min="1" minute, helper says "At least 30 seconds". Fix: correct the helper or allow seconds.
- F5 P2 H4. monitor-form.ts 313-315. "Timeout (ms)" raw milliseconds (10000) while interval and grace are minutes. Fix: seconds with a 10 default, or a unit suffix.
- F6 P2 H4. monitor-form.ts 313-315, 281, 253. Unit inconsistency across three numeric fields. Fix: one unit convention, stated in each label.
- F7 P2 H8. monitor-form.ts 336-410. "When to alert" holds eight controls; checkboxes sit in unaligned grid. Fix: single column under a "Notifications" subheading.
- F8 P2 H10. monitor-form.ts 139-143, 469. Seven method verbs; one example each for expected status and cron. Fix: default GET with others under More; short cron example.
- F9 P2 H6. monitor-form.ts 96-101, 412. Test result sits above buttons and does not persist when fields change. Fix: keep last test result beside the test button with timestamp.
- F10 P2 H3. monitor-form.ts 87-90, 430. Cancel top-right ghost link; submit at bottom of 24 fields. Fix: sticky footer with Cancel and primary.
- F11 P2 H4. monitor-form.ts 106. Type disabled when editing with no explanation. Fix: "Type can't change after creation" under the select.
- F12 P2 H9. monitor-form.ts 530-535. Save failures show raw e.message. Fix: map API field errors to their fields; generic message for the rest.
- F13 P2 H1. monitor-form.ts 316-332. Next-run preview not cleared when schedule type, cron or zone changes; can be stale. Fix: clear previewTimes on those changes.
- F14 P3 H8. Form grid at 390 px, styles.css 368-372. "Must contain text" and "Authentication" in narrow columns; Authentication touches panel edge. Fix: one column below 480 px.
- F15 P3 H10. monitor-form.ts 146-150, 254-257. Hyphen break "200-" / "299" on desktop. Fix: non-breaking hyphen or wider helper.

Persona red flags:
- Jordan: disabled Create with no reason (F1); URL starts invalid (F2); "Timeout (ms)" 10000 (F5); Type locked with no reason (F11).
- Sam: disabled submit not explained to screen reader; checkbox group under "Send alerts to" announced without count (monitor-form.ts 388-408).
- Casey: submit at bottom of 24-field scroll with Cancel at top (F10); grid crowds at 390 px (F14).
- Project persona, owner setting up a heartbeat job: ping URL only exists after save, so operator returns to copy it; grace in minutes while rest is ms (F5).

Minor observations:
- "Use the channels of parent folders" is checked by default and changes who gets paged; not explained.
- "Show next run times" disabled for heartbeat with no explanation.
- H1 "New monitor" and ghost Cancel are easy to miss.

Questions:
- Would a two-step flow (what, then when and whom) reduce the 24-field wall for a first-timer?
- Should the last successful test stay visible when the operator returns to edit?
- What must the operator know before saving, and what can wait?

### Screen 4: Channels (alert channels)

Design specificity verdict: Generic CRUD table with an add form. Only the masked recipient and chat-id hint are product-aware.

Heuristics (0-4):
1. Visibility of status: 2. Test and add show notices; Enable/Disable give none. F4 -> 3.
2. Match real world: 3. "Send test", "Delivery log", "Sends to" are plain. F8 -> 4.
3. User control: 2. Delete has no confirm or undo. F1 -> 3.
4. Consistency: 2. One-click Delete here vs two-step delete in monitor detail; Status is text, not badge. F5, F6 -> 3.
5. Error prevention: 1. One-click Delete silences every monitor using the channel; one-click Disable does so silently. F1 -> 2.
6. Recognition: 3. Actions visible and labelled. F7 -> 4.
7. Flexibility: 1. No bulk action, no shortcut.
8. Minimalism: 3. Clean page. F9 -> 4.
9. Error recovery: 2. Errors shown above list; delivery log keeps last error. F10 -> 3.
10. Help: 2. Helper text good; no guide to finding a chat id. F11 -> 3.

Total: 21/40, Acceptable.

Cognitive load: 1 failure (progressive disclosure: Telegram and Email fields both defined up front). Low. Four actions per row, at the limit.

Emotional journey: Calm at top. Valley: Delete beside Disable, same weight, no confirm. Valley: at 390 px each row is about 150 px with four stacked buttons. End: "Channel added. Send a test to check it reaches you." is a good close.

Strengths:
- Recipients and chat ids masked ("o***@pulse.test", "Chat ...3456"), safe on a shared screen.
- Add form states where the token goes and that it is never shown again.
- Post-add notice names the next step: send a test.

Findings:
- F1 P1 H5. channels.ts 263-271 and 61-63. Delete calls the API immediately; monitors using the channel silently stop paging. Fix: two-step confirm matching monitor detail, naming the number of affected monitors.
- F2 P2 H4. styles.css 221-233; channels.ts 53, 165-170. `td.actions` gets display:flex from the component `.actions` class, breaking table-cell layout; row divider stops short in the 1440 capture. Fix: flex on an inner div inside the cell.
- F3 P2 H4. channels.ts 45 and 33. "Sends to" value is num; header is not. Fix: align header to match.
- F4 P2 H1. channels.ts 241-249. Enable/Disable reload with no notice. Fix: notice such as "Ops email disabled. Monitors will not send there."
- F5 P2 H4. channels.ts 52. Status is text where the app uses badges. Fix: badge classes with "Enabled" and "Disabled".
- F6 P2 H4. channels.ts 58-60. Delivery log lacks aria-expanded and its label does not change. Fix: [attr.aria-expanded]="openLog() === c.id".
- F7 P2 H6. channels.ts 27-31. Empty state says "Add one below" without naming the two types. Fix: name them, matching the monitor form link text.
- F8 P3 H2. channels.ts 14, 41-43. Page "Alert channels", nav "Channels", monitor form "Telegram chat or email list". Fix: one noun.
- F9 P3 H8. channels.ts 104-155. Add form heavier than the list; Telegram and Email branches have no grouping hint. Fix: optional single type choice above grouped fields.
- F10 P2 H9. channels.ts 230-239. Send test failure clears the notice and shows the error at page top, far from the clicked row. Fix: result inline on that row.
- F11 P3 H10. channels.ts 129-131, 141. No guidance on finding a chat id or creating a bot beyond "From BotFather". Fix: one line with the BotFather step and how to get a chat id.
- F12 P2 H6. channels.ts 53-64; styles.css 165-170 at 390 px. Actions stack, about 8 px apart. Fix: two-column grid with 44 px targets, Delete separated.
- F13 P3 H4. channels.ts 120-150 (dark capture). Primary "Add channel" is near-white in dark mode, not emerald. Fix: confirm intent and document in SPEC.

Persona red flags:
- Jordan: "Chat id" needs a number or @channelname with no example of where to find it (F11); "Recipients" separator rule only in helper line.
- Sam: Delivery log lacks aria-expanded (F6); status is text with no icon (F5).
- Casey: stacked actions at 390 px make an accidental Delete tap likely, and nothing confirms it (F1, F12).
- Project persona, operator who must know alerts reach them: Send test result shown at page top and then gone (F10); disable or delete changes who gets paged with no warning (F1, F4).

Minor observations:
- "Chat ...3456" hint is cryptic for a first-timer.
- Telegram and Email rows show enabled/disabled by word only.
- Contrast not measured.

Questions:
- What if deleting a channel listed the monitors that would go silent before confirm?
- Should a disabled channel look visually separate so a silenced alert is not mistaken for a working one?
- What would a confident Send test look like, with the result on the row and the time it reached the chat?

### Scores summary (Assessment A)

| Screen | Heuristic total | Band | Verdict | Top P1 findings |
|---|---|---|---|---|
| Overview | 23/40 | Acceptable | Partly specific | F1 table overflow at 390 px; F2 nav wraps; F3 strip state by colour and hover only; F4 "0 ms" on Down rows |
| Monitor detail | 24/40 | Acceptable | Generic | F1 chart shows 500s as latency; F5 token rotation with no confirm |
| Create monitor | 21/40 | Acceptable | Interchangeable | F1 disabled submit with no reason |
| Channels | 21/40 | Acceptable | Generic CRUD | F1 one-click delete silences monitors |

## Impeccable critique, Assessment B (detector and browser evidence)

Run by a sub-agent that did not review the design.

- Source scans, all exit 0 with no findings: overview (`dashboard.ts`, `monitor-table.ts`, `status-badge.ts`, `hour-strip.ts`), monitor detail (`monitor-detail.ts`, `latency-chart.ts`), create monitor (`monitor-form.ts`), channels (`channels.ts`), shared styles (`styles.css`, accepted, not skipped).
- Rendered scans of `http://localhost:4200/login` at 1440x900 and 390x844: exit 0, no findings.
- Positive control: a scratch HTML file outside the repo returned three findings (gradient text, cramped padding, undersized text), so the detector runs on HTML input. It did not exercise the side-stripe border rule.
- **Not scanned in a browser:** overview, monitor detail, create monitor, channels. They need a signed-in session, and the sub-agent did not sign in. Only the source scans cover them.
- **Limits:** templates loaded through a separate `templateUrl` were not passed to the detector, so they were not scanned. A clean result here does not mean these screens are free of detector issues.

## Impeccable audit (code-level, run in-thread)

Measured from source:
- Hex colours in components: 0. Colours come from tokens.
- Transitions: none in `styles.css` or components. No motion to respect yet, and no `prefers-reduced-motion` rule.
- Focus: `:focus-visible` defined in `styles.css`. Skip link present, `<main id="main">`, `<nav aria-label="Main">`, `lang="en"`.
- Table headers use `scope="col"` in every table.
- Live regions: `role="status"` on notices, `aria-live="polite"` on the overview counts.
- Touch targets: `--control-h` is 44 px under `pointer: coarse`. Inline `style=` attributes in four templates (`dashboard.ts`, `incidents.ts`, `monitor-form.ts`): these need checking against the CSP and Trusted Types rules in the prod-like build.

Scores:

| # | Dimension | Score | Key finding |
|---|---|---|---|
| 1 | Accessibility | 2 | State in the hour strip is colour-only with a hover title; chart state is colour-only; contrast not measured |
| 2 | Performance | 3 | No transitions or heavy effects; no list virtualisation (not yet an issue at 25 monitors) |
| 3 | Theming | 3 | Tokens used throughout, no hex in components, dark mode present |
| 4 | Responsive | 1 | At 390 px the top nav wraps and clips, the "New monitor" button runs off the edge, the stat line is cut, and the table squeezes names to 3 lines |
| 5 | Implementation integrity | 2 | Layout is a generic admin stack; several verified issues above |
| | **Total** | **11/20** | **Acceptable** |

Audit P1 items: responsive table and nav at 390 px (dashboard), colour-only state in the hour strip and chart, and the one-click channel delete (from Assessment A).

## Three biggest problems (from the reviews)

1. Responsive layout breaks below 640 px: nav wraps, the table squeezes, and freshness (Checked) is hidden.
2. State is carried by colour alone in the hour strip and the latency chart, and failed checks are drawn as latency.
3. Destructive actions are one click: channel delete silences monitors, token rotation breaks a live heartbeat.

## Decisions to look at first

- Two open incidents at seed end (Admin panel and Dyndns sync), not one as the brief literally asked.
- Pi-hole sits in the Maintenance folder and shows 0.00% with a red last cell. The seed is correct to show the maintenance state, but a real outage hidden under it is the worst case the brief warns about.
- The `--worst-case` flag is written but not yet run.

## Not verified

- Contrast of muted text and state pairings (needs a measurement pass against SPEC 10.2).
- Authenticated screens in a browser (no session used by the detector).
- The prod-like build (`:8080`) console and CSP status. The inline `style=` attributes are a risk to confirm there.
- Real phone behaviour (human check).
