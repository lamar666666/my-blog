# Visitor site assistant implementation plan

**Goal:** One conversational assistant that answers from all public site content and performs registered visitor interactions with verified results.

**Architecture:** Preserve existing SSE progress and action cancellation. Add a unified /api/ai/turn planner returning either an answer intent or a validated action plan; questions go through existing grounded stream, explicit operations go through a bounded executor. Public site knowledge comes from server-owned records, published article metadata and current route context. No arbitrary code, selectors, external URLs or admin actions. Existing explicit modes remain optional overrides; default is automatic.

**Tech stack:** Vue/Pinia/router, Spring Boot/MyBatis-Plus, current model integration and tests.

## Contract

Turn request: `{messages:[{role,content}],page:{path,article?,query?,category?,tag?,page?}}`; published/allowed site routes only, query fields bounded. Reply: `{intent:'answer'|'actions',actions:[],message}`. Full action plan validates before any effect; max8 commands. Keep POST /ai/actions compatible.

Existing actions: search/query, open_article/slug, open_page/path, locate_heading/text, scroll_to/text, set_theme/theme.

New actions (all exact keys, bounded strings):
- browse_articles: query,category,tag,page (optional filters, string page1..1000; frontend confirms actual total).
- show_comments: slug.
- prepare_comment: slug,content,nickname?,parentId? (published article/valid top-level parent; no network write until visitor clicks a preview confirmation).
- copy_article_link: slug (visitor gesture confirmation if clipboard requires it).
- open_project: project, destination ('details'|'source'|'download'); catalog-owned IDs/URLs only; external/download uses visitor confirmation.
- open_game: game (duck|garden; game entry, no promise of autonomous gameplay).
- atlas_article: slug (navigate island map and reveal/select registered article; visibility verified).

## Tasks

- [ ] Backend: meaningful failing tests, grounded site records, turn intent and schema validation; extend source metadata to support page paths; article tag filtering; retain CSRF, limits and cancellation.
- [ ] Frontend controller: meaningful failing tests for schemas/cancel/confirmation; unified input, context, browse and actions, pause/resume, no stale effects; extract executor where practical.
- [ ] Public page capabilities: comment preview/confirm, atlas selection hook, project IDs/details/source/download, game entry; route/data readiness verification. Keep ordinary manual controls working.
- [ ] Review spec and code, resolve findings. Build/test isolated worktree and verify real public flows without posting test comments or accepting notification permissions.
- [ ] Merge only intended changes preserving current checkout edits, push and deploy with verified checksums/backups. Verify live assistant and update overview article to describe actual scope and limitations.

Acceptance examples: ask pet data location -> grounded project answer; browse AI category then open RAG -> actual route/category/result; atlas select published article -> verified selection; prepare reply -> filled preview but nothing posted until visitor confirmation; pause/manual route change -> no stale target interaction; open download -> fixed Release URL with explicit visitor control; no guessed claim of completed action.
