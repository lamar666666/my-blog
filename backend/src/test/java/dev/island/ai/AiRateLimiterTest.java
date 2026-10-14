package dev.island.ai;

import static org.junit.jupiter.api.Assertions.*;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class AiRateLimiterTest {
    static final class MutableClock extends Clock {
        Instant now=Instant.parse("2026-10-14T04:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}
        public Instant instant(){return now;}
        void advance(long millis){now=now.plusMillis(millis);}
    }
    @Test void rollingWindowExpiresEachAdmissionAtItsOwnBoundary() {
        var clock=new MutableClock(); var limiter=new AiRateLimiter(2,Duration.ofSeconds(300),1000,ZoneId.of("Asia/Shanghai"),clock);
        limiter.admit("a"); clock.advance(100000); limiter.admit("a"); clock.advance(199001);
        assertEquals("1",assertThrows(ResponseStatusException.class,()->limiter.admit("a")).getHeaders().getFirst("Retry-After"));
        clock.advance(999); assertDoesNotThrow(()->limiter.admit("a"));
        assertEquals("100",assertThrows(ResponseStatusException.class,()->limiter.admit("a")).getHeaders().getFirst("Retry-After"));
    }
    @Test void rejectedIpDoesNotDrainGlobalBudgetOrDelayItsWindow() {
        var clock=new MutableClock();var limiter=new AiRateLimiter(1,Duration.ofSeconds(300),3,ZoneId.of("Asia/Shanghai"),clock);
        limiter.admit("a");
        for(int i=0;i<10;i++)assertThrows(ResponseStatusException.class,()->limiter.admit("a"));
        assertDoesNotThrow(()->limiter.admit("b")); assertDoesNotThrow(()->limiter.admit("c"));
        clock.advance(300000);
        assertThrows(ResponseStatusException.class,()->limiter.admit("a"));
    }
    @Test void dailyCapResetsAtShanghaiMidnightAndDenialDoesNotChargeNextDay() {
        var clock=new MutableClock();clock.now=Instant.parse("2026-10-14T15:59:58.001Z");
        var limiter=new AiRateLimiter(1,Duration.ofSeconds(300),1,ZoneId.of("Asia/Shanghai"),clock);
        limiter.admit("a");
        assertEquals("2",assertThrows(ResponseStatusException.class,()->limiter.admit("b")).getHeaders().getFirst("Retry-After"));
        clock.advance(1999); assertDoesNotThrow(()->limiter.admit("b"));
        assertThrows(ResponseStatusException.class,()->limiter.admit("c"));
    }
    @Test void concurrentRequestsCannotExceedIpAllowanceAndDenialsLeaveGlobalRoom() throws Exception {
        var limiter=new AiRateLimiter(7,Duration.ofSeconds(300),8,ZoneId.of("Asia/Shanghai"),new MutableClock());
        var admitted=new AtomicInteger();var executor=Executors.newFixedThreadPool(16);var start=new CountDownLatch(1);
        try {
            var futures=new java.util.ArrayList<Future<?>>();
            for(int i=0;i<64;i++)futures.add(executor.submit(()->{try {start.await();limiter.admit("a");admitted.incrementAndGet();}catch(ResponseStatusException expected){assertEquals(429,expected.getStatusCode().value());}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}}));
            start.countDown();for(var future:futures)future.get(5,TimeUnit.SECONDS);
            assertEquals(7,admitted.get());assertDoesNotThrow(()->limiter.admit("b"));
            assertThrows(ResponseStatusException.class,()->limiter.admit("c"));
        }finally{executor.shutdownNow();}
    }
    @Test void concurrentDistinctVisitorsCannotExceedDailyBudget() throws Exception {
        var limiter=new AiRateLimiter(30,Duration.ofSeconds(300),7,ZoneId.of("Asia/Shanghai"),new MutableClock());
        var admitted=new AtomicInteger();var executor=Executors.newFixedThreadPool(16);var start=new CountDownLatch(1);
        try {
            var futures=new java.util.ArrayList<Future<?>>();
            for(int i=0;i<64;i++) {
                String address="visitor-"+i;
                futures.add(executor.submit(()->{try {start.await();limiter.admit(address);admitted.incrementAndGet();}catch(ResponseStatusException expected){assertEquals(429,expected.getStatusCode().value());}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}}));
            }
            start.countDown();for(var future:futures)future.get(5,TimeUnit.SECONDS);
            assertEquals(7,admitted.get());
        }finally{executor.shutdownNow();}
    }
}
