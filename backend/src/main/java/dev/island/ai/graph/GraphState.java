package dev.island.ai.graph;

import dev.island.ai.AiController;
import dev.island.ai.AiService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class GraphState {
    public record Candidate(String slug,String title) {}
    public record Observation(AiController.Page page,List<Candidate> candidates,List<String> headings,String theme) {}
    public record Command(String id,Map<String,String> action) {}
    public record Result(String commandId,Map<String,String> action,boolean success,String error,Observation observation) {}
    public String id,runId;
    public long version;
    public static final String CURRENT_GRAPH_VERSION="visitor-graph-2";
    public String graphVersion;
    public String summary="";
    public int modelCalls;
    public long reportedTokens,modelMillis;
    public String status="IDLE",node="LOAD_CONTEXT",message="",mode="auto",goal="";
    public int steps,decisions,retries;
    public Observation observation;
    public Command command;
    public List<AiController.Message> messages=new ArrayList<>(),answerMessages=new ArrayList<>();
    public List<Result> results=new ArrayList<>();
    public List<Map<String,String>> options=List.of();
    public List<AiService.Related> sources=List.of();
}
