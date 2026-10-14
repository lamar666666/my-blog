# Assistant quality and reliability plan

Approved scope: improve the existing Java visitor assistant rather than clone every LangChain/LangGraph feature.

- Centralize the thirteen tool schemas and policies, preserve publication/route checks, optionally use native tool calls, and permit at most one invalid-output repair.
- Preserve bounded historical summaries and structured task facts without turning planned actions into completed facts.
- Improve semantic chunks and keyword/vector fusion, provide a reproducible evaluation fixture, and retry retrieval at most once when evidence is absent.
- Persist owner/admin-protected node/model/retrieval traces and a bounded checkpoint history. Never persist credentials or model request bodies in traces.
- Freeze compiled graph definitions; version persisted graph state and reject incompatible active restores.
- Bound model calls, reported tokens and execution time; apply limited retries only to classified transient model failures. Browser writes/confirmed external effects are never automatically replayed.
- Verify component contracts, cancellation/ownership, budget boundaries, memory and retrieval fixtures, all backend tests and frontend build. Report deterministic metrics separately from real-model evaluation.

Files are split by ownership between graph runtime/telemetry, tool/model protocol, retrieval/evaluation, and isolated memory component. Existing user changes remain intact.
