package dev.island.embedding;

import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** One local worker, with database CAS claims allowing safe restart or another instance. */
@Component
@EnableScheduling
public class IndexJobWorker {
    private final IndexJobQueue queue;
    private final RetrievalService retrieval;
    public IndexJobWorker(IndexJobQueue queue,RetrievalService retrieval) { this.queue=queue; this.retrieval=retrieval; }
    @Scheduled(fixedDelayString="${app.embed.worker-delay-ms:2000}",initialDelayString="${app.embed.worker-initial-delay-ms:5000}")
    public void tick() {
        if(Boolean.TRUE.equals(retrieval.embeddingStatus().get("configured")) && !retrieval.enabled()) return;
        IndexJobQueue.Job job=queue.claim(System.currentTimeMillis());
        if(job==null) return;
        RetrievalService.IndexResult result=retrieval.indexVersion(job.articleId(),job.articleVersion());
        if(result.status().equals("failed")) queue.fail(job,result.errorCode(),result.retryable(),System.currentTimeMillis());
        else queue.complete(job,result.status(),result.errorCode(),0);
    }
}

