package dev.island.ai.graph;

import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Repository
public class JdbcGraphCheckpointStore implements GraphCheckpointStore {
    private static final long TTL=Duration.ofHours(2).toMillis();
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    public JdbcGraphCheckpointStore(JdbcTemplate jdbc,ObjectMapper json) {this(jdbc,json,new DataSourceTransactionManager(jdbc.getDataSource()));}
    @Autowired public JdbcGraphCheckpointStore(JdbcTemplate jdbc,ObjectMapper json,PlatformTransactionManager transactions) {
        this.jdbc=jdbc;this.json=json;this.transaction=new TransactionTemplate(transactions);
    }
    public GraphState create(String owner) {
        long now=System.currentTimeMillis();
        jdbc.update("DELETE FROM assistant_checkpoint WHERE expires_at < ?",now);
        jdbc.update("DELETE FROM assistant_checkpoint_history WHERE created_at < ?",now-Duration.ofHours(24).toMillis());
        jdbc.update("DELETE FROM assistant_trace WHERE created_at < ?",now-Duration.ofDays(7).toMillis());
        if(jdbc.queryForObject("SELECT COUNT(*) FROM assistant_checkpoint WHERE owner_hash=?",Long.class,owner)>=10)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"会话数量已达上限，请清理旧会话");
        GraphState state=new GraphState();state.id=UUID.randomUUID().toString();
        state.graphVersion=GraphState.CURRENT_GRAPH_VERSION;
        jdbc.update("INSERT INTO assistant_checkpoint(id,owner_hash,version,state_json,updated_at,expires_at) VALUES(?,?,0,?,?,?)",
            state.id,owner,json.writeValueAsString(state),now,now+TTL);
        return state;
    }
    public GraphState load(String id,String owner) {
        var rows=jdbc.queryForList("SELECT state_json FROM assistant_checkpoint WHERE id=? AND owner_hash=? AND expires_at>?",
            id,owner,System.currentTimeMillis());
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"会话不存在或已过期");
        return json.readValue(rows.get(0).get("state_json").toString(),GraphState.class);
    }
    public void save(GraphState state,String owner,long expectedVersion) {
        long previous=state.version;
        long now=System.currentTimeMillis();
        String serialized;
        try{state.version=expectedVersion+1;serialized=json.writeValueAsString(state);}finally{state.version=previous;}
        if(serialized.length()>64000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"会话状态过大，请开启新会话");
        transaction.executeWithoutResult(status->{
            int updated=jdbc.update("UPDATE assistant_checkpoint SET version=?,state_json=?,updated_at=?,expires_at=? WHERE id=? AND owner_hash=? AND version=? AND expires_at>?",
                expectedVersion+1,serialized,now,now+TTL,state.id,owner,expectedVersion,now);
            if(updated!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"任务状态已变化，请刷新后继续");
            jdbc.update("INSERT INTO assistant_checkpoint_history(thread_id,version,run_id,node,status,graph_version,state_json,created_at) VALUES(?,?,?,?,?,?,?,?)",
                state.id,expectedVersion+1,state.runId,state.node,state.status,state.graphVersion,serialized,now);
            // Keep a bounded history rather than grow a row per step forever.
            jdbc.update("DELETE FROM assistant_checkpoint_history WHERE thread_id=? AND version < ?",state.id,Math.max(0,expectedVersion-99));
        });
        state.version=expectedVersion+1;
    }
    public void delete(String id,String owner) {
        transaction.executeWithoutResult(status->{if(jdbc.update("DELETE FROM assistant_checkpoint WHERE id=? AND owner_hash=?",id,owner)==1){
            jdbc.update("DELETE FROM assistant_checkpoint_history WHERE thread_id=?",id);jdbc.update("DELETE FROM assistant_trace WHERE thread_id=?",id);
        }});
    }
}
