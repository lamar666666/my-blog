package dev.island.ai.graph;

public interface GraphCheckpointStore {
    GraphState create(String owner);
    GraphState load(String id,String owner);
    void save(GraphState state,String owner,long expectedVersion);
    void delete(String id,String owner);
}
