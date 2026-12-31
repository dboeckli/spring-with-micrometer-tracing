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
class LoggingWithElasticsearchIT {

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
    void elasticsearch_has_logs_after_hello_call() {
        // 1) Aktion auslösen, die Logs erzeugt
        String helloUrl = "http://localhost:" + port + "/hello";
        ResponseEntity<String> helloResponse = restClient.get().uri(helloUrl).retrieve().toEntity(String.class);
        log.info("Hello response: status={}, body={}", helloResponse.getStatusCode(), helloResponse.getBody());
        assertEquals(HttpStatus.OK, helloResponse.getStatusCode());

        // 2) Elasticsearch Query: neueste Dokumente in den letzten Minuten
        final String esSearchUrl = "http://localhost:9200/_search";

        String queryJson = """
                {
                  "size": 5,
                  "sort": [{ "@timestamp": { "order": "desc" } }],
                  "query": {
                    "bool": {
                      "filter": [
                        { "range": { "@timestamp": { "gte": "now-5m" } } }
                      ]
                    }
                  }
                }
                """;

        ResponseEntity<String> resp = await().atMost(Duration.ofSeconds(90))
            .pollDelay(Duration.ofSeconds(3))
            .pollInterval(Duration.ofSeconds(3))
            .conditionEvaluationListener(
                    c -> log.info("Polling Elasticsearch ({}ms): {}", c.getRemainingTimeInMS(), esSearchUrl))
            .until(() -> restClient.method(HttpMethod.GET)
                .uri(esSearchUrl)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(queryJson)
                .retrieve()
                .toEntity(String.class),
                    r -> r.getStatusCode().is2xxSuccessful() && r.getBody() != null && containsHits(r.getBody()));

        log.info("Elasticsearch response: {}", pretty(resp.getBody()));
    }

    private boolean containsHits(String body) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(body);
            JsonNode hits = root.path("hits").path("hits");
            return hits.isArray() && !hits.isEmpty();
        }
        catch (Exception e) {
            log.warn("Failed to parse Elasticsearch JSON", e);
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