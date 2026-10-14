package dev.island.graph;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class GraphFreezeTest {
    @Test void compiledDefinitionDoesNotChangeWhenBuilderIsReused() {
        var builder=new StateGraph(new StateSchema(Map.of("value",StateSchema.replace())))
            .node("one",(s,c)->Map.of("value","one")).node("two",(s,c)->Map.of("value","two"))
            .entry("one").edge("one",StateGraph.END);
        var frozen=builder.compile();builder.edge("one","two");
        assertEquals("one",frozen.run().proceed().state().get("value"));
        assertEquals("two",builder.compile().run().proceed().state().get("value"));
    }
}
