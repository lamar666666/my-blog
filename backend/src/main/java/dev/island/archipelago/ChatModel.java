package dev.island.archipelago;

import java.util.List;
import java.util.function.Consumer;

/** The engine's only dependency on the outside world: turn messages into a streamed completion. */
public interface ChatModel {
    record Msg(String role, String content) {}
    void stream(List<Msg> messages, Consumer<String> onDelta);
}
