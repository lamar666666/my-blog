package dev.island.article;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/atlas")
public class AtlasController {
    private final AtlasGraphService graph;
    public AtlasController(AtlasGraphService graph) { this.graph = graph; }

    @GetMapping("/graph")
    public AtlasGraphService.Graph graph() { return graph.graph(); }
}
