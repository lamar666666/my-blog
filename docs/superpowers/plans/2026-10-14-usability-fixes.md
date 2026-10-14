# Assistant quota and mobile reading fixes

User requests: loosen visitor quota, fix old article detail overflow on mobile, continue improving unfinished site assistant QA.

- [ ] Diagnose proxy/IP and successful admission counters; implement configurable rolling per-IP allowance (default 30/5min) with exact Retry-After. Keep global cost cap configurable, default 1000/day; denied requests do not consume allowance, automatic turn+answer still count once. Honor trusted proxy only after Nginx overwrites untrusted Forwarded/X-Forwarded-* headers; backend is internal.
- [ ] Reproduce mobile overflow on published older code-heavy articles at 320/375/390 widths. Correct grid/flex intrinsic sizing and long text/code/table/image containment; local code/table scrolling rather than hiding page overflow.
- [ ] Review and test quota expiry/concurrency/denial/global budget/continuation, build frontend and inspect mobile layout. Deploy with backups and verified packages; finish comment preview, island selection and interrupted operation QA without publishing test comments.

No admin or destructive actions. Preserve README/SEO/push/Admin edits and unrelated assets in primary checkout. Worktree C:/Users/l3221/.codex/worktrees/site-assistant/my-blog remains the implementation workspace.
