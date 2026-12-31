package ch.dboeckli.example.otel.observability;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "spring.docker.compose.skip.in-tests=false" })
@ActiveProfiles("local")
@Slf4j
@AutoConfigureMetrics
@AutoConfigureTracing
public class TracingWithJaegerAndZipkinIT {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    RestClient.Builder restClientBuilder;

    RestClient restClient;

    @LocalServerPort
    int port;

    @BeforeEach
    void setUp() {
        restClient = restClientBuilder.build();
    }

    @Test
    void jaeger_has_traces_after_hello_call() {
        // 1) Aktion auslösen, die Metriken erzeugt
        String helloUrl = "http://localhost:" + port + "/hello";
        ResponseEntity<String> helloResponse = restClient.get().uri(helloUrl).retrieve().toEntity(String.class);
        log.info("Hello response: status={}, body={}", helloResponse.getStatusCode(), helloResponse.getBody());
        assertEquals(HttpStatus.OK, helloResponse.getStatusCode());

        String service = "spring-with-micrometer-tracing";
        final String jaegerSearchUrl = "http://localhost:16686/api/traces?limit=20&lookback=1h&service="
                + URLEncoder.encode(service, StandardCharsets.UTF_8);

        ResponseEntity<String> resp = await().atMost(Duration.ofSeconds(60))
            .pollDelay(Duration.ofSeconds(2))
            .pollInterval(Duration.ofSeconds(2))
            .conditionEvaluationListener(
                    c -> log.info("Polling Jaeger ({}ms): {}", c.getRemainingTimeInMS(), jaegerSearchUrl))
            .until(() -> restClient.get()
                .uri(jaegerSearchUrl)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .toEntity(String.class),
                    r -> r.getStatusCode().is2xxSuccessful() && r.getBody() != null
                            && containsJaegerTraces(r.getBody()));

        log.info("Jaeger response traces: {}", pretty(resp.getBody()));
    }

    @Test
    void zipkin_has_traces_after_hello_call() {
        // 1) Aktion auslösen, die Metriken erzeugt
        String helloUrl = "http://localhost:" + port + "/hello";
        ResponseEntity<String> helloResponse = restClient.get().uri(helloUrl).retrieve().toEntity(String.class);
        log.info("Hello response: status={}, body={}", helloResponse.getStatusCode(), helloResponse.getBody());
        assertEquals(HttpStatus.OK, helloResponse.getStatusCode());

        // Zipkin V2 API: Suche der letzten Traces (JSON-Array, jeder Eintrag ist ein
        // Trace mit Spans)
        String zipkinQueryUrl = "http://localhost:9411/api/v2/traces?limit=20&lookback=" + (60 * 60 * 1000);

        ResponseEntity<String> resp = await().atMost(Duration.ofSeconds(60))
            .pollDelay(Duration.ofSeconds(2))
            .pollInterval(Duration.ofSeconds(2))
            .conditionEvaluationListener(
                    c -> log.info("Polling Zipkin ({}ms): {}", c.getRemainingTimeInMS(), zipkinQueryUrl))
            .until(() -> restClient.get()
                .uri(zipkinQueryUrl)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .toEntity(String.class),
                    r -> r.getStatusCode().is2xxSuccessful() && r.getBody() != null
                            && containsZipkinTraces(r.getBody()));

        log.info("Zipkin response traces: {}", pretty(resp.getBody()));
    }

    private boolean containsJaegerTraces(String body) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(body);
            JsonNode data = root.get("data");
            return data != null && data.isArray() && !data.isEmpty();
        }
        catch (Exception e) {
            log.warn("Failed to parse Jaeger JSON", e);
            return false;
        }
    }

    private boolean containsZipkinTraces(String body) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(body);
            return root.isArray() && !root.isEmpty();
        }
        catch (Exception e) {
            log.warn("Failed to parse Zipkin JSON", e);
            return false;
        }
    }

    private String pretty(String body) {
        try {
            Object json = OBJECT_MAPPER.readValue(body, Object.class);
            return OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(json);
        }
        catch (Exception _) {
            return body;
        }
    }

}
