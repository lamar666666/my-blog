package dev.island.ai.graph;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import dev.island.embedding.RetrievalService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;

/** Metadata is available only behind SecurityConfig's ADMIN matcher. */
@RestController
@RequestMapping("/api/admin/ai/graph")
public class GraphTraceController {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ArticleMapper articles;
    private final RetrievalService retrieval;
    public GraphTraceController(JdbcTemplate jdbc,ObjectMapper json,ArticleMapper articles,RetrievalService retrieval){this.jdbc=jdbc;this.json=json;this.articles=articles;this.retrieval=retrieval;}
    private dev.island.embedding.IndexJobQueue indexJobs;
    @org.springframework.beans.factory.annotation.Autowired
    public void setIndexJobs(dev.island.embedding.IndexJobQueue indexJobs) { this.indexJobs=indexJobs; }
    @GetMapping("/index-jobs") public Map<String,Object> indexJobs() {
        var result=new java.util.LinkedHashMap<String,Object>(indexJobs.overview());
        result.put("embedding",retrieval.embeddingStatus()); return result;
    }
    @PostMapping("/index-jobs/{id}/retry") public Map<String,Object> retryIndexJob(@PathVariable UUID id) {
        if(!indexJobs.retry(id.toString())) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"任务不是可重试的失败任务，或文章版本已变化");
        return Map.of("id",id.toString(),"status","queued");
    }
    @PostMapping("/reindex") public Map<String,Object> reindex() {
        if(!retrieval.enabled())throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"向量服务尚未配置或暂时不可用");
        var published=articles.selectList(new QueryWrapper<Article>().select("id").eq("published",true));
        for(var article:published)indexJobs.enqueue(article.id,true);
        return Map.of("queued",published.size(),"status","queued");
    }
    @GetMapping("/runs") public List<Map<String,Object>> runs() {
        return jdbc.queryForList("SELECT run_id,thread_id,MAX(created_at) AS updated_at,COUNT(*) AS events FROM assistant_trace GROUP BY run_id,thread_id ORDER BY updated_at DESC LIMIT 50")
            .stream().map(row->Map.<String,Object>of("runId",row.get("run_id"),"threadId",row.get("thread_id"),"updatedAt",row.get("updated_at"),"events",row.get("events"))).toList();
    }
    @GetMapping("/runs/{run}/trace") public List<Map<String,Object>> trace(@PathVariable UUID run) {
        return jdbc.queryForList("SELECT node,kind,detail_json,created_at FROM assistant_trace WHERE run_id=? ORDER BY id LIMIT 300",run.toString())
            .stream().map(row->Map.<String,Object>of("node",row.get("node"),"kind",row.get("kind"),"detail",json.readValue(row.get("detail_json").toString(),Map.class),"createdAt",row.get("created_at"))).toList();
    }
    @GetMapping("/runs/{run}/checkpoints") public List<Map<String,Object>> checkpoints(@PathVariable UUID run) {
        return jdbc.queryForList("SELECT version,node,status,graph_version,created_at FROM assistant_checkpoint_history WHERE run_id=? ORDER BY version",run.toString())
            .stream().map(row->Map.<String,Object>of("version",row.get("version"),"node",row.get("node"),"status",row.get("status"),"graphVersion",Objects.toString(row.get("graph_version"),"legacy"),"createdAt",row.get("created_at"))).toList();
    }
}
