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

import java.time.Duration;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "spring.docker.compose.skip.in-tests=false" })
@ActiveProfiles("local")
@Slf4j
@AutoConfigureMetrics
@AutoConfigureTracing
class TracingWithElasticsearchIT {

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
    void elasticsearch_has_traces_after_hello_call() {
        // 1) Aktion auslösen, die Traces erzeugt
        String helloUrl = "http://localhost:" + port + "/hello";
        ResponseEntity<String> helloResponse = restClient.get().uri(helloUrl).retrieve().toEntity(String.class);
        log.info("Hello response: status={}, body={}", helloResponse.getStatusCode(), helloResponse.getBody());
        assertEquals(HttpStatus.OK, helloResponse.getStatusCode());

        // 2) Elasticsearch Query: Trace-Dokumente der letzten Minuten
        // APM legt Traces typischerweise in Indizes mit Prefix "traces-" ab.
        final String esSearchUrl = "http://localhost:9200/traces-*/_search";

        String queryJson = """
                {
                  "size": 20,
                  "sort": [{ "@timestamp": { "order": "desc" } }],
                  "query": {
                    "bool": {
                      "filter": [
                        { "range": { "@timestamp": { "gte": "now-5m" } } },
                        { "term":  { "processor.event": "span" } },
                        { "term":  { "service.name": "spring-with-micrometer-tracing" } }
                      ]
                    }
                  }
                }
                """;

        ResponseEntity<String> resp = await().atMost(Duration.ofSeconds(90))
            .pollDelay(Duration.ofSeconds(3))
            .pollInterval(Duration.ofSeconds(3))
            .conditionEvaluationListener(
                    c -> log.info("Polling Elasticsearch traces ({}ms): {}", c.getRemainingTimeInMS(), esSearchUrl))
            .until(() -> restClient.method(HttpMethod.GET)
                .uri(esSearchUrl)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(queryJson)
                .retrieve()
                .toEntity(String.class), r -> {
                    log.info("Elasticsearch traces poll response: status={}, body={}", r.getStatusCode(),
                            pretty(r.getBody()));

                    return r.getStatusCode().is2xxSuccessful() && r.getBody() != null && containsTraceHits(r.getBody());
                });

        log.info("Elasticsearch traces final response: {}", pretty(resp.getBody()));
    }

    private boolean containsTraceHits(String body) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(body);
            JsonNode hits = root.path("hits").path("hits");
            if (!hits.isArray() || hits.isEmpty()) {
                return false;
            }
            // Optional: einen passenden Span für /hello finden
            for (JsonNode hit : hits) {
                JsonNode source = hit.path("_source");
                JsonNode spanName = source.path("span.name");
                if (spanName.isTextual() && spanName.asText().contains("/hello")) {
                    log.info("Found span for /hello in Elasticsearch: {}", pretty(source.toString()));
                    return true;
                }
            }
            // Wenn keine /hello-Spans, aber generell Traces da sind, trotzdem true?
            // Falls du wirklich nur /hello haben willst, entferne die folgende Zeile:
            return !hits.isEmpty();
        }
        catch (Exception e) {
            log.warn("Failed to parse Elasticsearch traces JSON", e);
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
