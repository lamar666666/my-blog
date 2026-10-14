package dev.island.embedding;
import com.sun.net.httpserver.HttpServer;
import dev.island.article.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class RetrievalFusionTest {
    private HttpServer server;
    private ArticleMapper articles;
    private ArticleEmbeddingMapper vectors;
    private RetrievalService service;
    private int dimensions=1024;
    @BeforeEach void setup() throws Exception {
        articles=mock(ArticleMapper.class); vectors=mock(ArticleEmbeddingMapper.class);
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/embeddings",exchange->{
            exchange.getRequestBody().readAllBytes();
            byte[] body=("{\"data\":[{\"embedding\":["+"0.1,".repeat(dimensions-1)+"0.1]}]}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,body.length); try(var out=exchange.getResponseBody()){out.write(body);}
        }); server.start();
        service=new RetrievalService(vectors,articles,new ObjectMapper(),"test","http://127.0.0.1:"+server.getAddress().getPort(),"test",mock(ArticleIndexWriter.class));
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void fusionIgnoresBm25MagnitudeAndPrivateCandidates() {
        var a=RetrievalQualityTest.article(1,"Redis","TTL"); var b=RetrievalQualityTest.article(2,"Redis","TTL");
        var draft=RetrievalQualityTest.article(3,"Redis","secret"); draft.published=false;
        when(vectors.nearest(anyString(),anyInt())).thenReturn(List.of(Map.of("article_id",3L,"distance",0.0,"chunk_index",0),Map.of("article_id",2L,"distance",0.2,"chunk_index",1),Map.of("article_id",1L,"distance",0.3,"chunk_index",0)));
        when(articles.searchBm25(anyString(),anyInt())).thenReturn(List.of(Map.of("id",1L,"score",10.0),Map.of("id",2L,"score",1.0)));
        var first=service.rank("Redis",List.of(a,b,draft));
        when(articles.searchBm25(anyString(),anyInt())).thenReturn(List.of(Map.of("id",1L,"score",100000.0),Map.of("id",2L,"score",0.001)));
        var second=service.rank("Redis",List.of(a,b,draft));
        assertEquals(first.stream().map(m->m.article().id).toList(),second.stream().map(m->m.article().id).toList());
        assertEquals(first.stream().map(RetrievalService.Match::score).toList(),second.stream().map(RetrievalService.Match::score).toList());
        assertEquals(2,first.size());
    }
    @Test void winningChunkIsNotHiddenByLongPreviousNeighbor() {
        var a=RetrievalQualityTest.article(1,"Redis","fallback");
        when(vectors.nearest(anyString(),anyInt())).thenReturn(List.of(Map.of("article_id",1L,"distance",0.1,"chunk_index",1)));
        when(vectors.neighbors(1,0,2)).thenReturn(List.of(Map.of("chunk_index",0,"chunk_text","前文".repeat(500)),Map.of("chunk_index",1,"chunk_text","TTL 关键命中"),Map.of("chunk_index",2,"chunk_text","后文")));
        var hit=service.rank("TTL",List.of(a)).getFirst();
        assertTrue(hit.snippet().startsWith("TTL 关键命中")); assertTrue(hit.snippet().length()<=900);
    }
    @Test void invalidQueryDimensionsFallBackWithoutDatabaseVectorCall() {
        dimensions=3;
        var a=RetrievalQualityTest.article(1,"Redis TTL","正文");
        assertEquals(1,service.rank("Redis TTL",List.of(a)).size());
        verify(vectors,never()).nearest(anyString(),anyInt()); assertFalse(service.enabled());
    }
}
