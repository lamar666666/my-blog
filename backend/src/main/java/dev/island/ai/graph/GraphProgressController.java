package dev.island.ai.graph;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

/** Only goal metadata is exposed here; full checkpoint payloads remain private. */
@RestController
@RequestMapping("/api/admin/ai/graph/runs")
public class GraphProgressController {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public GraphProgressController(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    @GetMapping("/{run}/progress") public Map<String,Object> progress(@PathVariable UUID run){
        var rows=jdbc.queryForList("SELECT state_json FROM assistant_checkpoint_history WHERE run_id=? ORDER BY version DESC LIMIT 1",run.toString());
        if(rows.isEmpty())return Map.of("available",false,"taskGoals",List.of());
        var state=json.readTree(rows.getFirst().get("state_json").toString());
        var goals=state.path("taskGoals");
        return Map.of("available",true,"goal",state.path("goal").asText(""),"status",state.path("status").asText(""),
            "taskGoals",goals.isArray()?json.convertValue(goals,List.class):List.of());
    }
}
