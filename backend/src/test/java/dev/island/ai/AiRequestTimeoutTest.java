package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import dev.island.article.ArticleMapper;
import dev.island.embedding.RetrievalService;
import tools.jackson.databind.ObjectMapper;

class AiRequestTimeoutTest {
    @Test void regularAndStructuredCallsDefaultToSixtySeconds() throws Exception {
        var service=service();var client=client(service);
        service.completeChat(new AiService.Prepared(List.of(),List.of()));
        service.structuredCompletion(List.of(Map.of("role","user","content","question")));
        var requests=ArgumentCaptor.forClass(HttpRequest.class);
        verify(client,times(2)).send(requests.capture(),any(HttpResponse.BodyHandler.class));
        requests.getAllValues().forEach(request->assertEquals(Duration.ofSeconds(60),request.timeout().orElseThrow()));
    }
    @Test void configuredTimeoutIsClampedBetweenTenAndOneHundredTwentySeconds() throws Exception {
        var service=service();var client=client(service);
        for(int value:List.of(2,90,200)) {
            ReflectionTestUtils.setField(service,"requestTimeoutSeconds",value);
            service.structuredCompletion(List.of());
        }
        var requests=ArgumentCaptor.forClass(HttpRequest.class);
        verify(client,times(3)).send(requests.capture(),any(HttpResponse.BodyHandler.class));
        assertEquals(List.of(Duration.ofSeconds(10),Duration.ofSeconds(90),Duration.ofSeconds(120)),requests.getAllValues().stream().map(r->r.timeout().orElseThrow()).toList());
    }
    private AiService service(){return new AiService(mock(ArticleMapper.class),mock(RetrievalService.class),new ObjectMapper(),"key","http://localhost","test",600);}
    private HttpClient client(AiService service) throws Exception {
        var client=mock(HttpClient.class);HttpResponse<String> response=mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);when(response.body()).thenReturn("{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");
        doReturn(response).when(client).send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class));
        ReflectionTestUtils.setField(service,"http",client);return client;
    }
}
