# How we work on Router Page (for every orchestrator thread)

Read this first, then `docs/STATUS.md`. The owner speaks Egyptian Arabic, so reply in Arabic. Code, commits and docs are in English.

## Roles
| Role | Who | How |
|---|---|---|
| Orchestrator / planner / reviewer | Opus (you) | Plan, debate, delegate, review diffs, run the full gate yourself, merge. Do small fixes yourself. |
| Implementer | Claude Sonnet 5.5, effort **high** | `delegate_task`, provider `claudeAgent_2`, model `claude-sonnet-5-5`, options `{effort: "high"}`, `isolation: "worktree"`. Run several in parallel when the files don't overlap; say which files each one must NOT touch. |
| Debater | Gemini 4 Neon, thought_level high | Provider `antigravity`. Debate every architectural or security plan until it says AGREED; accept or argue each objection. Keep ONE thread per product line (see below) and send follow-ups with `t3_thread_send`. Never start a new thread per plan. |

Debate threads:
- **Desktop:** `thread:delegated-task:command%3Amcp%3A3dc42cdb-9b4a-4418-a9b0-3481fd0c0b98%3Adelegate-task%3Ab0ee3eca-ae37-49fa-bbf6-0fd9f083bb53`
- **Mobile:** `thread:delegated-task:command%3Amcp%3A5b0adc61-3294-4254-90ac-f30171bf1637%3Adelegate-task%3A4c2aa127-0fe8-4a5f-8179-06ddbbaf89cc`

## Flow
1. Collect the owner's feedback. It's often screenshots plus Arabic notes; map every item.
2. Plan. Debate architecture or security with Neon until it AGREES.
3. Delegate, with precise briefs: scope, files, what not to touch, the verify steps, and the test budget.
4. Review the diff (security-sensitive code yourself) and look at the screenshots yourself.
5. Merge to `main` locally (`--no-ff`). Then run the full gate ONCE: `npm run test:modern`, `npm run test:legacy`, `npm run hg531:modern` (from `browser/`), with output piped through grep.
6. Update `docs/STATUS.md` (a "Round N" section). Tell the owner what to test, in Arabic, and keep it short.

## Test budget (the owner's quota)
- Implementers run only targeted tests while they work. They run typecheck + unit + their touched e2e specs ONCE per channel at the end, with summarised output. No full gates; never rerun a flaky test more than once.
- The orchestrator runs the full gates once, after merging.

## Hard rules
- Never `--no-sandbox` in the app. The e2e harness now FAILS if its sandbox probe fails; `ROUTERPAGE_E2E_NO_SANDBOX=1` is the explicit opt-in.
- Real routers (HG531 at 192.168.1.250, ZyXEL VMG3625 at 192.168.1.1) are READ-ONLY for automation: GET pages only, no logins, no submits. The owner tests sign-in by hand, with the wrong password ONCE only.
- Passwords live in `safeStorage` only. They never go to a renderer or a log, and they're passed as CDP call arguments.
- Don't run `npm run start:*` on the owner's profile from automation. Use test harness profiles.
- Never capture the owner's whole screen.
- Commit locally only; never push unless asked. Commit messages end with the Co-Authored-By line for the model that wrote them.
- **Don't raise image licences.** The owner handles them himself, so put no notes in READMEs or builds.
- Private info (the owner's email) never goes to external services.

## Owner priorities
- Functionality first, then fidelity to the design (docs/design-handoff).
- Size is secondary.
- Everything must work on weak PCs and Windows 7 (the Legacy build).
- He likes fast, parallel progress and short Arabic status updates with clear "test this" steps.
