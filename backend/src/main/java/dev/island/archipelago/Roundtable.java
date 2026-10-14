package dev.island.archipelago;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Sequential-turn orchestrator: agents are agents.get(0) moderator + the rest as panel.
 * Each round the panel speaks in order; the moderator reviews and marks 【继续】/【收敛】.
 * Everything observable flows out as SessionEvents — the engine holds no transport concerns.
 */
public final class Roundtable {
    public record Utterance(String agentId, String text, int round) {}

    private static final int MAX_TRANSCRIPT_UTTERANCES = 8;
    private static final int MAX_TRANSCRIPT_CHARS = 3200;

    private final Agent moderator;
    private final List<Agent> panel;
    private final ChatModel model;
    private final int maxRounds;
    private final Consumer<SessionEvent> sink;
    private final Blackboard board = new Blackboard();
    private final List<Utterance> transcript = new ArrayList<>();
    private String verdict = "";

    public Roundtable(List<Agent> agents, ChatModel model, int maxRounds, Consumer<SessionEvent> sink) {
        if (agents == null || agents.size() < 2) throw new IllegalArgumentException("roundtable needs a moderator and at least one panel agent");
        this.moderator = agents.get(0);
        this.panel = List.copyOf(agents.subList(1, agents.size()));
        this.model = model;
        this.maxRounds = Math.max(1, maxRounds);
        this.sink = sink;
    }

    public Blackboard board() { return board; }
    public List<Utterance> transcript() { return List.copyOf(transcript); }
    public String verdict() { return verdict; }

    public void discuss(String topic) {
        try {
            speak(moderator, openingUser(topic), 0, false);
            boolean conclude = false;
            for (int round = 1; round <= maxRounds && !conclude; round++) {
                sink.accept(new SessionEvent.Round(round));
                for (Agent agent : panel) speak(agent, turnUser(topic, round), round, false);
                MarkerParser.Turn review = speak(moderator, reviewUser(topic, round), round, true);
                conclude = review.decision() == MarkerParser.Decision.CONCLUDE;
            }
            sink.accept(new SessionEvent.Verdict(verdict));
            sink.accept(new SessionEvent.Done());
        } catch (RuntimeException e) {
            sink.accept(new SessionEvent.Failed(e.getMessage() == null ? "圆桌讨论失败" : e.getMessage()));
        }
    }

    private MarkerParser.Turn speak(Agent agent, String user, int round, boolean review) {
        sink.accept(new SessionEvent.Think(agent.id()));
        sink.accept(new SessionEvent.Speak(agent.id(), round, agent == moderator));
        StringBuilder raw = new StringBuilder();
        int[] emitted = {0};
        model.stream(List.of(
                new ChatModel.Msg("system", systemPrompt(agent, review)),
                new ChatModel.Msg("user", user)),
            delta -> {
                raw.append(delta);
                int safe = MarkerParser.visibleLength(raw.toString());
                if (safe > emitted[0]) {
                    sink.accept(new SessionEvent.Delta(agent.id(), raw.substring(emitted[0], safe)));
                    emitted[0] = safe;
                }
            });
        MarkerParser.Turn turn = MarkerParser.parse(agent.id(), raw.toString(), round);
        String visible = turn.text();
        if (visible.length() > emitted[0])
            sink.accept(new SessionEvent.Delta(agent.id(), visible.substring(emitted[0])));
        for (MarkerParser.Note note : turn.notes())
            if (board.post(note.section(), agent.id(), note.text(), round))
                sink.accept(new SessionEvent.Note(note.section(), agent.id(), note.text()));
        transcript.add(new Utterance(agent.id(), visible, round));
        if (agent == moderator) verdict = visible;
        sink.accept(new SessionEvent.Spoke(agent.id(), visible));
        return turn;
    }

    private String systemPrompt(Agent agent, boolean review) {
        StringBuilder prompt = new StringBuilder(agent.persona());
        prompt.append("""

            你们正在「群岛圆桌」进行多智能体讨论。规则：
            - 全程中文；单次发言 60-160 字，直给、有立场、不客套；
            - 可以引用其他成员观点或黑板条目，但不得复述已有内容当发言；
            - 若有值得沉淀的信息，在发言末尾另起行写：【事实】内容 或 【风险】内容 或 【共识】内容（每条一行，没有就不写）；标记与正文之间空一行。""");
        if (review)
            prompt.append("\n- 本轮小结后，必须单独一行输出【继续】（还有关键分歧未解决）或【收敛】（可以下结论了）。");
        return prompt.toString();
    }

    private String contextBlock() {
        StringBuilder out = new StringBuilder();
        String boardText = board.render();
        if (!boardText.isEmpty()) out.append("【共享黑板】\n").append(boardText).append('\n');
        if (!transcript.isEmpty()) {
            out.append("【讨论记录】\n");
            int from = Math.max(0, transcript.size() - MAX_TRANSCRIPT_UTTERANCES);
            for (int i = from; i < transcript.size(); i++) {
                Utterance u = transcript.get(i);
                out.append(u.agentId()).append('：').append(u.text()).append('\n');
            }
        }
        String ctx = out.toString();
        return ctx.length() > MAX_TRANSCRIPT_CHARS ? ctx.substring(ctx.length() - MAX_TRANSCRIPT_CHARS) : ctx;
    }

    private String openingUser(String topic) {
        return "议题：" + topic + "\n\n你是主持人。开场：复述议题、点明讨论要点、给各成员分工（" + panelNames() + "）。这是开场白，不是小结，不用写收敛标记。";
    }

    private String turnUser(String topic, int round) {
        return "议题：" + topic + "\n\n" + contextBlock() + "第 " + round + " 轮，轮到你发言。只发你自己的言，别替别人说话。";
    }

    private String reviewUser(String topic, int round) {
        return "议题：" + topic + "\n\n" + contextBlock() + "第 " + round + " 轮结束。你是主持人：先一句话小结本轮进展（这句话会作为结论候选保留），再判断分歧是否收敛，输出【继续】或【收敛】。";
    }

    private String panelNames() {
        StringBuilder names = new StringBuilder();
        for (Agent a : panel) names.append(a.name()).append('（').append(a.role()).append("）、");
        return names.substring(0, names.length() - 1);
    }
}
