package dev.island.ai.graph;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/** Thread-scoped model accounting; traces never include model request bodies or keys. */
@Service
public class GraphTelemetry {
    private static final ThreadLocal<Context> CURRENT=new ThreadLocal<>();
    private record Context(GraphTelemetry telemetry,GraphState state,String owner,GraphCheckpointStore store,String node) {}
    public interface Scope extends AutoCloseable {void close();}
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    @Value("${app.ai.graph.max-model-calls:12}") private int maxCalls=12;
    @Value("${app.ai.graph.token-budget:32000}") private int tokenBudget=32000;
    @Value("${app.ai.graph.execution-millis:180000}") private long executionMillis=180000;
    @Value("${app.ai.graph.model-retries:1}") private int retries=1;
    public GraphTelemetry(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public Scope scope(GraphState state,String owner,GraphCheckpointStore store,String node) {
        Context previous=CURRENT.get();CURRENT.set(new Context(this,state,owner,store,node));
        return ()->{if(previous==null)CURRENT.remove();else CURRENT.set(previous);};
    }
    public static void beforeModel(int maxOutputTokens) {
        Context c=CURRENT.get();if(c==null)return;
        GraphState s=c.state();
        if(s.modelCalls>=c.telemetry().maxCalls||s.reportedTokens>=c.telemetry().tokenBudget||s.modelMillis>=c.telemetry().executionMillis)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"任务资源预算已用完，请缩小请求范围");
        s.modelCalls++;c.store().save(s,c.owner(),s.version);
        event("MODEL_START",Map.of("call",s.modelCalls,"maxOutputTokens",maxOutputTokens));
    }
    public static GraphState currentState(){Context c=CURRENT.get();return c==null?null:c.state();}
    public static void node(String name){Context c=CURRENT.get();if(c!=null)CURRENT.set(new Context(c.telemetry(),c.state(),c.owner(),c.store(),name));}
    public static <T> T modelWithRetry(java.util.function.Supplier<T> call) {
        Context c=CURRENT.get();int allowed=c==null?0:Math.max(0,Math.min(2,c.telemetry().retries));
        for(int attempt=0;;attempt++)try{return call.get();}catch(ResponseStatusException e){
            String reason=e.getReason();
            boolean transientFailure=SetOfTransient.matches(e.getStatusCode().value(),reason);
            if(!transientFailure||attempt>=allowed)throw e;
            event("MODEL_RETRY",Map.of("attempt",attempt+1,"httpStatus",e.getStatusCode().value()));
            try{Thread.sleep(200L*(attempt+1));}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw e;}
        }
    }
    private static final class SetOfTransient {
        static boolean matches(int status,String reason){return (status==502||status==503||status==504||status==429)
            && java.util.Set.of("AI 服务暂时不可用，请稍后再试","AI 响应超时，请稍后再试","AI 服务繁忙，请稍后再试").contains(java.util.Objects.toString(reason,""));}
    }
    public static void modelFinished(long elapsedMs,int promptTokens,int completionTokens,boolean reported,boolean success) {
        Context c=CURRENT.get();if(c==null)return;
        c.state().modelMillis+=Math.max(0,elapsedMs);
        if(reported)c.state().reportedTokens+=(long)Math.max(0,promptTokens)+Math.max(0,completionTokens);
        event("MODEL_RESULT",Map.of("elapsedMs",Math.max(0,elapsedMs),"promptTokens",Math.max(0,promptTokens),"completionTokens",Math.max(0,completionTokens),"usageReported",reported,"success",success));
        c.store().save(c.state(),c.owner(),c.state().version);
    }
    public static void event(String kind,Map<String,?> data) {
        Context c=CURRENT.get();if(c==null)return;
        c.telemetry().record(c.state(),c.node(),kind,data);
    }
    public void record(GraphState s,String node,String kind,Map<String,?> data) {
        if(jdbc==null||s.runId==null)return;
        String detail=json.writeValueAsString(data);
        if(detail.length()>6000)detail=json.writeValueAsString(Map.of("truncated",true));
        jdbc.update("INSERT INTO assistant_trace(thread_id,run_id,node,kind,detail_json,created_at) VALUES(?,?,?,?,?,?)",
            s.id,s.runId,node,kind,detail,System.currentTimeMillis());
    }
}
