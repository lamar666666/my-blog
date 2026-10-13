# Blog assistant implementation plan

**Goal:** Show real retrieval progress and supplied sources, and execute validated read-only site actions with interruption and a visible control state.

**Architecture:** Keep the existing SSE chat endpoint. Send named progress and metadata events after creating the emitter, then answer deltas. Add a separate structured action planner endpoint which only permits search, article navigation, heading location, and theme changes. Vue executes validated commands sequentially, verifies route/element results, and pauses on trusted user input. No arbitrary JavaScript, external URLs, admin actions or account changes.

**Tech stack:** Vue, Pinia, Spring Boot, existing model API and retrieval service.

- [ ] Backend: tests for pinned source alignment, status events and action validation; emit real retrieval states, supply excerpts, implement structured planner.
- [ ] Frontend: tests for SSE framing and command validation; add source disclosure and progress UI, command execution controller, pause/resume/stop and reduced-motion aware border.
- [ ] Cleanup: verify named obsolete repository identities, remove only requested prototype directories and canonical temporary logs; preserve source/executable/data.
- [ ] Content: rewrite content/curated/ai-chat-feature.md (building-ai-assistant) to match verified streaming, retrieval, action and interruption behavior; back up the existing article before writing.
- [ ] Verify: frontend build/tests, backend tests, browser action and takeover checks, deploy with backups, verify public page and SSE.

Files: backend ai controllers/services/tests; frontend AiChat.vue, api.ts and new assistant modules/tests/styles. Review all changes and execute in this session; user already requested implementation and deployment in the existing project.

Acceptance: exact excerpts and article identities align with model context; terminal SSE states include error/cancel; validate entire action plan before executing any command. Pausing blocks pending effects, resuming does not replay completed commands, target headings are checked against the current article, controls remain accessible during navigation. Planner timeouts/errors stop visibly, never execute a partial or invalid plan. Verify retrieval/source disclosure and manual takeover in the browser before release. Flow border appears only while controlling, and reduced motion disables its movement.
