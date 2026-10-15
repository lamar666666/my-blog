package dev.island.embedding;

import dev.island.article.Article;
import dev.island.article.ArticleMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Database-backed queue. Network work never holds the enqueue/claim transaction. */
@Service
public class IndexJobQueue {
    public static final int MAX_ATTEMPTS = 3;
    public static final long LEASE_MS = 300_000;
    public record Job(String id, long articleId, String articleVersion, int attempts, long leaseUntil, String claimToken) {}
    private final JdbcTemplate jdbc;
    private final ArticleMapper articles;
    private final TransactionTemplate transaction;
    public IndexJobQueue(JdbcTemplate jdbc, ArticleMapper articles, PlatformTransactionManager transactions) {
        this.jdbc=jdbc; this.articles=articles;
        transaction=new TransactionTemplate(transactions);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }
    public void enqueue(long articleId) { enqueue(articleId,false); }
    public void enqueue(long articleId,boolean force) {
        transaction.executeWithoutResult(tx -> {
            Article article=articles.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Article>().eq("id",articleId).last("FOR UPDATE"));
            long now=System.currentTimeMillis();
            if(article==null || !Boolean.TRUE.equals(article.published)) {
                supersede(articleId,null,now); return;
            }
            String version=version(article);
            supersede(articleId,version,now);
            if(force) jdbc.update("UPDATE article_index_job SET status='superseded' WHERE article_id=? AND article_version=? AND status IN ('succeeded','failed')",articleId,version);
            // A restored publication with the same content needs a fresh task after withdrawal.
            int revived=jdbc.update("UPDATE article_index_job SET status='queued',attempts=0,next_attempt_at=?,error_code=NULL,updated_at=? WHERE article_id=? AND article_version=? AND status='superseded'",now,now,articleId,version);
            if(revived==0 && jdbc.queryForObject("SELECT COUNT(*) FROM article_index_job WHERE article_id=? AND article_version=?",Integer.class,articleId,version)==0)
                jdbc.update("INSERT INTO article_index_job(id,article_id,article_version,status,attempts,next_attempt_at,created_at,updated_at) VALUES (?,?,?,'queued',0,?,?,?)",UUID.randomUUID().toString(),articleId,version,now,now,now);
        });
    }
    private void supersede(long id,String version,long now) {
        String sql="UPDATE article_index_job SET status='superseded',lease_until=NULL,claim_token=NULL,updated_at=? WHERE article_id=? AND status IN ('queued','running','failed','succeeded')";
        if(version==null) jdbc.update(sql,now,id); else jdbc.update(sql+" AND article_version<>?",now,id,version);
    }
    public Job claim(long now) {
        return transaction.execute(tx -> claimInTransaction(now));
    }
    private Job claimInTransaction(long now) {
        // Expired leases consume an attempt, including crashes: bounded recovery never loops forever.
        jdbc.update("UPDATE article_index_job SET status='failed',error_code='lease_expired',lease_until=NULL,claim_token=NULL,updated_at=? WHERE status='running' AND lease_until<=? AND attempts>=?",now,now,MAX_ATTEMPTS);
        var candidates=jdbc.queryForList("SELECT id FROM article_index_job WHERE attempts<? AND ((status='queued' AND next_attempt_at<=?) OR (status='running' AND lease_until<=?)) ORDER BY created_at LIMIT 10",MAX_ATTEMPTS,now,now);
        for(var row:candidates) {
            String id=row.get("id").toString(), token=UUID.randomUUID().toString();
            int claimed=jdbc.update("UPDATE article_index_job SET status='running',attempts=attempts+1,lease_until=?,claim_token=?,updated_at=? WHERE id=? AND attempts<? AND ((status='queued' AND next_attempt_at<=?) OR (status='running' AND lease_until<=?))",now+LEASE_MS,token,now,id,MAX_ATTEMPTS,now,now);
            if(claimed==1) return jdbc.queryForObject("SELECT * FROM article_index_job WHERE id=? AND claim_token=?",(rs,n)->new Job(rs.getString("id"),rs.getLong("article_id"),rs.getString("article_version"),rs.getInt("attempts"),rs.getLong("lease_until"),rs.getString("claim_token")),id,token);
        }
        return null;
    }
    public void complete(Job job,String status,String error,long nextAttemptAt) {
        jdbc.update("UPDATE article_index_job SET status=?,error_code=?,next_attempt_at=?,lease_until=NULL,claim_token=NULL,updated_at=? WHERE id=? AND status='running' AND claim_token=?",status,error,nextAttemptAt,System.currentTimeMillis(),job.id(),job.claimToken());
    }
    public void fail(Job job,String code,boolean retryable,long now) {
        boolean retry=retryable && job.attempts()<MAX_ATTEMPTS;
        complete(job,retry?"queued":"failed",code,now+30_000L*(1L << (job.attempts()-1)));
    }
    public boolean retry(String id) {
        return Boolean.TRUE.equals(transaction.execute(tx -> {
            var rows=jdbc.queryForList("SELECT article_id,article_version FROM article_index_job WHERE id=? AND status='failed'",id);
            if(rows.isEmpty()) return false;
            var row=rows.getFirst(); Article article=articles.selectById(((Number)row.get("article_id")).longValue());
            if(article==null || !Boolean.TRUE.equals(article.published) || !version(article).equals(row.get("article_version"))) {
                jdbc.update("UPDATE article_index_job SET status='superseded',updated_at=? WHERE id=? AND status='failed'",System.currentTimeMillis(),id); return false;
            }
            return jdbc.update("UPDATE article_index_job SET status='queued',attempts=0,next_attempt_at=?,error_code=NULL,updated_at=? WHERE id=? AND status='failed'",System.currentTimeMillis(),System.currentTimeMillis(),id)==1;
        }));
    }
    public Map<String,Object> overview() {
        Map<String,Long> summary=new LinkedHashMap<>();
        for(String state:List.of("queued","running","succeeded","failed","superseded")) summary.put(state,0L);
        for(var row:jdbc.queryForList("SELECT status,COUNT(*) AS total FROM article_index_job GROUP BY status")) summary.put(row.get("status").toString(),((Number)row.get("total")).longValue());
        var jobs=jdbc.queryForList("SELECT j.*,a.title AS article_title FROM article_index_job j LEFT JOIN article a ON a.id=j.article_id ORDER BY j.updated_at DESC LIMIT 50").stream().map(row -> {
            Map<String,Object> result=new LinkedHashMap<>();
            result.put("id",row.get("id")); result.put("articleId",row.get("article_id")); result.put("articleTitle",row.get("article_title")); result.put("articleVersion",row.get("article_version")); result.put("status",row.get("status")); result.put("attempts",row.get("attempts")); result.put("maxAttempts",MAX_ATTEMPTS); result.put("errorCode",row.get("error_code")); result.put("nextAttemptAt",row.get("next_attempt_at")); result.put("leaseUntil",row.get("lease_until")); result.put("createdAt",row.get("created_at")); result.put("updatedAt",row.get("updated_at")); return result;
        }).toList();
        return Map.of("summary",summary,"jobs",jobs,"maxAttempts",MAX_ATTEMPTS);
    }
    static String version(Article article) {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            for(String value:List.of(Objects.toString(article.title,""),Objects.toString(article.content,""),Objects.toString(article.excerpt,""),Objects.toString(article.tags,""))) {
                byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch(Exception e) { throw new IllegalStateException("Version hash unavailable",e); }
    }
}




