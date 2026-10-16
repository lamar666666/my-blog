package dev.island.article;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class TextMatchTest {
    @Test void concatenatedTechNamesExpandToSpacedVariants() {
        var v = TextMatch.variants("springboot");
        assertTrue(v.contains("spring boot"), "springboot must expand to the spaced form used in article text");
        assertEquals(List.of("spring boot"), v, "only derived forms are returned; callers keep the original term");
        assertEquals(List.of(), TextMatch.variants("redis"), "already-atomic terms gain no noise");
    }

    @Test void mixedCaseAndSymbolsStillExpand() {
        assertTrue(TextMatch.variants("SpringBoot").contains("spring boot"));
        assertTrue(TextMatch.variants("mybatis-plus").isEmpty(), "already-separated names need no extra variant");
    }
}
