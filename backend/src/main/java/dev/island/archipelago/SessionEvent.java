package dev.island.archipelago;

/** Events emitted by a running session; the host maps them to SSE frames or logs. */
public sealed interface SessionEvent {
    enum Kind { ROUND, THINK, SPEAK, DELTA, SPOKE, NOTE, VERDICT, DONE, FAILED }
    Kind kind();

    record Round(int n) implements SessionEvent { public Kind kind() { return Kind.ROUND; } }
    record Think(String agent) implements SessionEvent { public Kind kind() { return Kind.THINK; } }
    record Speak(String agent, int round, boolean moderator) implements SessionEvent { public Kind kind() { return Kind.SPEAK; } }
    record Delta(String agent, String text) implements SessionEvent { public Kind kind() { return Kind.DELTA; } }
    record Spoke(String agent, String text) implements SessionEvent { public Kind kind() { return Kind.SPOKE; } }
    record Note(Blackboard.Section section, String agent, String text) implements SessionEvent { public Kind kind() { return Kind.NOTE; } }
    record Verdict(String text) implements SessionEvent { public Kind kind() { return Kind.VERDICT; } }
    record Done() implements SessionEvent { public Kind kind() { return Kind.DONE; } }
    record Failed(String reason) implements SessionEvent { public Kind kind() { return Kind.FAILED; } }
}
