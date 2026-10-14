# Session conversation memory

`GraphMemory` is a deterministic, session-scoped component. It has no network calls,
API-key dependency, global preference store, or model summarization mode.

Integration:

```java
private final GraphMemory memory = new GraphMemory();
var compact = memory.compact(state.summary, state.messages);
state.summary = compact.summary();
state.messages = new ArrayList<>(compact.recentMessages());
var prompt = memory.messages(state.summary, state.messages, GraphMemory.TaskFacts.from(state));
```

Persist `summary` with graph checkpoints, defaulting older checkpoints to an empty
string. Compact when conversation history changes and when loading older unbounded
checkpoints. Do not compact summaries as if they were new conversational messages.
Generate task facts at prompt time from current graph state; clear or replace graph
goal/results/pending command when starting a new task so previous receipts are not
mistaken for outcomes of the new task.

The summary is valid JSON containing role-attributed excerpts, capped at 1600 Java
characters. It keeps the oldest excerpt and a rolling tail. Recent history keeps
up to eight messages and 2200 characters. Prompt history plus structured facts
occupies at most 1800 characters, so the composed prompt fits ten messages, 4000
characters total, and 2000 characters per message. Latest user content is kept up
to the existing 2000-character message limit; overlong external inputs are clipped.
Prompt construction removes trailing assistant messages before budgeting, ensuring
the final message is the actual latest user request. Non-user/assistant roles and
blank messages are discarded.

History is explicitly marked as untrusted, lossy historical data in an assistant
message. It never becomes a system/developer message or a synthetic latest user
request. Assistant prose, including plans and claims of completion, is never parsed
into verified task results. `TaskFacts.from` projects only successful client receipts,
current goal/observation, and a command whose status is `WAITING_CONFIRMATION`.
Facts are structured JSON and remain separate from historical excerpts. Prompt
projection may omit old receipts/observation/action details to meet its budget;
the full graph state remains the execution source of truth. Prompt role separation
reduces privilege confusion but cannot guarantee an LLM will ignore injection text;
tool permissions and receipt validation must still be enforced by the executor.

This is a bounded lossy memory, not a transcript archive: omitted middle turns and
truncated excerpt tails cannot be recovered. It does not automatically infer or
save sensitive lasting preferences. Historical preferences can occur as quoted
session excerpts and must not be promoted into global user profile settings.

Validation (Java 21, isolated target directory):

```powershell
$env:JAVA_HOME='D:\software\jdk21'
mvn -q -f .runtime/memory-validation/pom.xml -Dtest=GraphMemoryTest test
```

The isolated POM compiles application sources but includes only `GraphMemoryTest`
in test compilation to avoid concurrent independent test additions. These tests
exercise deterministic budgets and facts; no external model or browser integration
is exercised by this standalone suite.
