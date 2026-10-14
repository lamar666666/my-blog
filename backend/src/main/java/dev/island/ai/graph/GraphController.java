package dev.island.ai.graph;

import dev.island.ai.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/ai/graph")
public class GraphController {
    private final AssistantGraph graph;
    private final AiService ai;
    private final GraphTelemetry telemetry;
    private final GraphAnswerPreparation preparation;
    private final ExecutorService workers=Executors.newVirtualThreadPerTaskExecutor();
    public GraphController(AssistantGraph graph,AiService ai,GraphTelemetry telemetry,GraphAnswerPreparation preparation){this.graph=graph;this.ai=ai;this.telemetry=telemetry;this.preparation=preparation;}
    public record Start(@NotNull UUID runId,@NotBlank @Size(max=500) String message,
                        @NotBlank @Pattern(regexp="auto|chat|actions") String mode,@NotNull GraphState.Observation observation) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String k,Object v){throw new IllegalArgumentException("未知任务字段");}
    }
    public record Claim(@NotNull UUID runId,@NotNull UUID commandId) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String k,Object v){throw new IllegalArgumentException("未知命令字段");}
    }
    public record Receipt(@NotNull UUID runId,@NotNull UUID commandId,boolean success,@Size(max=200) String error,@NotNull GraphState.Observation observation) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String k,Object v){throw new IllegalArgumentException("未知结果字段");}
    }
    public record Control(@NotNull UUID runId,@NotBlank @Pattern(regexp="pause|resume|stop|wait") String operation,GraphState.Observation observation) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String k,Object v){throw new IllegalArgumentException("未知控制字段");}
    }
    public record Answer(@NotNull UUID runId) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String k,Object v){throw new IllegalArgumentException("未知回答字段");}
    }
    private String owner(HttpServletRequest request) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(request.getSession().getId().getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e){throw new IllegalStateException("无法识别会话",e);}
    }
    @PostMapping("/sessions") public GraphState create(HttpServletRequest request){return graph.create(owner(request));}
    @GetMapping("/sessions/{id}") public GraphState get(@PathVariable UUID id,HttpServletRequest request){return graph.get(id.toString(),owner(request));}
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    @PostMapping("/sessions/{id}/delete") public void delete(@PathVariable UUID id,HttpServletRequest request){graph.delete(id.toString(),owner(request));}
    @PostMapping("/sessions/{id}/start") public GraphState start(@PathVariable UUID id,@Valid @RequestBody Start input,HttpServletRequest request){return graph.start(id.toString(),owner(request),input.runId().toString(),input.message(),input.mode(),input.observation(),request.getRemoteAddr());}
    @PostMapping("/sessions/{id}/claim") public GraphState claim(@PathVariable UUID id,@Valid @RequestBody Claim input,HttpServletRequest request){return graph.claim(id.toString(),owner(request),input.runId().toString(),input.commandId().toString());}
    @PostMapping("/sessions/{id}/receipt") public GraphState receipt(@PathVariable UUID id,@Valid @RequestBody Receipt input,HttpServletRequest request){return graph.receipt(id.toString(),owner(request),input.runId().toString(),input.commandId().toString(),input.success(),input.error(),input.observation(),request.getRemoteAddr());}
    @PostMapping("/sessions/{id}/control") public GraphState control(@PathVariable UUID id,@Valid @RequestBody Control input,HttpServletRequest request){return graph.control(id.toString(),owner(request),input.runId().toString(),input.operation(),input.observation(),request.getRemoteAddr());}
    @PostMapping(path="/sessions/{id}/stream",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable UUID id,@Valid @RequestBody Answer input,HttpServletRequest request,HttpServletResponse response) {
        String thread=id.toString(),owner=owner(request),run=input.runId().toString(),address=request.getRemoteAddr();
        GraphState state=graph.beginAnswer(thread,owner,run,address);
        response.setHeader("X-Accel-Buffering","no");
        response.setHeader("Cache-Control","no-cache, no-store");
        var emitter=new SseEmitter(120000L);var cancellation=new StreamCancellation();
        Runnable interrupt=()->{cancellation.cancel();graph.answerInterrupted(thread,owner,run);};
        emitter.onTimeout(interrupt);emitter.onError(e->interrupt.run());emitter.onCompletion(interrupt);
        cancellation.deadline(java.time.Duration.ofSeconds(120));
        cancellation.attachWorker(workers.submit(()->{
            try {
                cancellation.check();emitter.send(SseEmitter.event().name("progress").data(java.util.Map.of("stage","retrieving","message","正在检索已发布内容"),MediaType.APPLICATION_JSON));
                GraphAnswerPreparation.Result selection;
                try(var scope=telemetry.scope(state,owner,graph.checkpoints(),"RETRIEVE")){selection=preparation.prepare(state,address);}
                var prepared=selection.prepared();
                cancellation.check();if(!graph.generating(thread,owner,run,prepared.related()))throw new IllegalStateException("任务已停止");
                emitter.send(SseEmitter.event().name("meta").data(prepared.related(),MediaType.APPLICATION_JSON));
                if(!selection.sufficient()) {
                    emitter.send(SseEmitter.event().data(selection.notice()));
                    if(!graph.answerDone(thread,owner,run,selection.notice()))throw new IllegalStateException("任务已停止");
                    emitter.send(SseEmitter.event().name("done").data(""));emitter.complete();return;
                }
                emitter.send(SseEmitter.event().name("progress").data(java.util.Map.of("stage","generating","message","正在生成回答"),MediaType.APPLICATION_JSON));
                var reply=new StringBuilder();
                var generating=graph.generatingState(thread,owner,run);
                try(var scope=telemetry.scope(generating,owner,graph.checkpoints(),"GENERATE")) {
                    ai.streamChat(prepared,delta->{try{cancellation.check();if(reply.length()<2000)reply.append(delta,0,Math.min(delta.length(),2000-reply.length()));emitter.send(SseEmitter.event().data(delta));}catch(Exception e){throw new RuntimeException(e);}},cancellation);
                }
                cancellation.check();if(!graph.answerDone(thread,owner,run,reply.toString()))throw new IllegalStateException("任务已停止");
                emitter.send(SseEmitter.event().name("done").data(""));emitter.complete();
            }catch(Exception e){interrupt.run();try{emitter.send(SseEmitter.event().name("error").data("回答中断，可以继续或重新提问"));}catch(Exception ignored){}emitter.complete();}
            finally{cancellation.cancel();}
        }));
        return emitter;
    }
    @jakarta.annotation.PreDestroy void close(){workers.shutdownNow();}
}
