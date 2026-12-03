package vn.rikkei.helpdesk.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import vn.rikkei.helpdesk.common.BusinessException;

class AiInfrastructureTest {

    private FakeLlmServer fake;

    @BeforeEach
    void startFake() {
        fake = new FakeLlmServer();
    }

    @AfterEach
    void stopFake() {
        if (fake != null) {
            fake.close();
        }
        Thread.interrupted();
    }

    @ParameterizedTest
    @MethodSource("invalidConfigurations")
    void invalidConfigurationReturnsSanitized503WithoutHttp(String baseUrl, String key, String model, int timeout) {
        String base = "<fake>".equals(baseUrl) ? fake.baseUrl() : baseUrl;
        LlmClient client = new LlmClient(new ObjectMapper(), base, key, model, timeout);
        assertThatThrownBy(() -> client.complete(List.of(Map.of("role", "user", "content", "test"))))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatus().value()).isEqualTo(503);
                    assertThat(ex.getCode()).isEqualTo("AI_UNAVAILABLE");
                    assertThat(ex.getMessage()).doesNotContain("private-key", "Exception");
                });
        assertThat(fake.requests()).isEmpty();
    }

    static Stream<Arguments> invalidConfigurations() {
        return Stream.of(
                Arguments.of("<fake>", "", "model", 1),
                Arguments.of("<fake>", null, "model", 1),
                Arguments.of("<fake>", "private-key", "", 1),
                Arguments.of("<fake>", "private-key", null, 1),
                Arguments.of("", "private-key", "model", 1),
                Arguments.of(null, "private-key", "model", 1),
                Arguments.of("file:///tmp/private", "private-key", "model", 1),
                Arguments.of("not a valid URL", "private-key", "model", 1),
                Arguments.of("<fake>", "private-key", "model", 0),
                Arguments.of("<fake>", "private-key\r\ninjected", "model", 1));
    }

    @Test
    void connectionFailureBecomes503() {
        String base = fake.baseUrl();
        fake.close();
        fake = null;
        LlmClient client = new LlmClient(new ObjectMapper(), base, "test-key", "model", 1);
        assertThatThrownBy(() -> client.complete(List.of(Map.of("role", "user", "content", "test"))))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo("AI_UNAVAILABLE"));
    }

    @Test
    void retryDelayPreservesInterruptionAndReturns503() {
        Thread.currentThread().interrupt();
        assertThatThrownBy(() -> new RetryDelay().pause(1000))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo("AI_UNAVAILABLE"));
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    void cacheIsBoundedAndEvictsLeastRecentlyUsedEntry() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.parse("2026-12-03T00:00:00Z"));
        TriageCache cache = new TriageCache(clock);
        TriageResponse response = new TriageResponse(null, null, List.of(), "", true, "model");
        for (int i = 0; i < 1000; i++) {
            cache.put(new TriageRequest("Subject " + i, "Body"), response);
        }
        assertThat(cache.get(new TriageRequest("Subject 0", "Body"))).isNotNull();
        cache.put(new TriageRequest("Subject 1000", "Body"), response);
        assertThat(cache.get(new TriageRequest("Subject 1", "Body"))).isNull();
        assertThat(cache.get(new TriageRequest("Subject 0", "Body"))).isNotNull();
        assertThat(cache.get(new TriageRequest("Subject 1000", "Body"))).isNotNull();
    }

    @Test
    void cachedResponseCannotBeMutatedThroughArticleList() {
        List<TriageResponse.ArticleSuggestion> articles = new ArrayList<>();
        articles.add(new TriageResponse.ArticleSuggestion(1L, "Title"));
        TriageResponse response = new TriageResponse("BILLING", "LOW", articles, "Reply", false, "model");
        articles.clear();
        assertThat(response.articles()).hasSize(1);
        assertThatThrownBy(() -> response.articles().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void unbalancedModelOutputDoesNotCauseQuadraticRescanning() throws Exception {
        AiOutputParser parser = new AiOutputParser(new ObjectMapper());
        String body = new ObjectMapper().writeValueAsString(Map.of("choices",
                List.of(Map.of("message", Map.of("content", "{".repeat(100_000))))));
        long start = System.nanoTime();
        assertThatThrownBy(() -> parser.parse(body, List.of(), "model")).isInstanceOf(InvalidAiOutputException.class);
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2000);
    }
}
