# Java assistant graph implementation plan

Goal: implement stateful, checkpointed visitor orchestration inside the existing Spring Boot application; no separate AI service.

Architecture: Java nodes load context, route intent, dispatch one validated action, observe the browser receipt, and route again. Answer nodes retain existing retrieval/SSE. PostgreSQL stores owner-scoped checkpoints using optimistic version checks. Browser effects remain behind existing allowlists and confirmation controls.

1. Add graph state and checkpoint store. Verify owner isolation, atomic version updates and persistence using H2 JDBC tests (no PostgreSQL extension test scope).
2. Add graph engine. Verify one-step dispatch, duplicate receipts, stop during planning, bounded loops, clarification continuity and answer transitions with deterministic model fixtures.
3. Add CSRF-protected session/start/claim/receipt/control/stream endpoints. Retain legacy APIs for compatibility. Validate public observations and bind sessions to the existing HttpSession.
4. Extend planner with an internal graph context and uncharged continuation decisions. Admit the initial visitor turn once; enforce per-run model/action limits.
5. Add a Vue graph transport/driver and connect existing page executor. Persist thread IDs and pending receipts; restore without auto-executing. Browser results update server checkpoints. Keep gesture confirmations and takeover cancellation.
6. Verify frontend driver, backend graph behavior, API ownership/CSRF, existing tests and frontend production build. Document limitations, including uncertain browser effects after interruption and bounded recent memory.

Acceptance: all existing registered visitor actions can use the graph; only a successful receipt advances the run; repeated receipts do not redispatch; cancelled model results cannot revive a stopped run; graph state survives recreation of the store; reload requires user-driven resume; administrator and arbitrary browser control remain excluded.
