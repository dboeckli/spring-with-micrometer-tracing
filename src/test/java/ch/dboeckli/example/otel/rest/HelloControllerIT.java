package ch.dboeckli.example.otel.rest;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "management.tracing.export.otlp.enabled=false", "management.logging.export.otlp.enabled=false",
                "management.otlp.metrics.export.enabled=false" })
@ActiveProfiles("local")
@Slf4j
class HelloControllerIT {

    @LocalServerPort
    int port;

    @Autowired
    RestClient.Builder restClientBuilder;

    RestClient restClient;

    @BeforeEach
    void setUp() {
        restClient = restClientBuilder.build();
    }

    @Test
    void hello_returnsHelloMessage() {
        String url = "http://localhost:" + port + "/hello";
        ResponseEntity<String> response = restClient.get().uri(url).retrieve().toEntity(String.class);

        assertAll(() -> assertThat(response.getStatusCode().is2xxSuccessful()).isTrue(),
                () -> assertThat(response.getBody()).isEqualTo("{\"message\":\"hello\"}"));
    }

    @Test
    void hello_logsMessage_viaLogbackAppender() {
        Logger logger = (Logger) LoggerFactory.getLogger(HelloController.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        String url = "http://localhost:" + port + "/hello";
        restClient.get().uri(url).retrieve().toEntity(String.class);
        List<ILoggingEvent> logEvents = listAppender.list;

        assertAll(() -> assertNotNull(logEvents), () -> assertEquals(1, logEvents.size()),
                () -> assertThat(logEvents.getFirst().getFormattedMessage()).contains(HelloController.HELLO_MESSAGE),
                () -> assertThat(logEvents.getFirst().getMDCPropertyMap().get("traceId")).isNotBlank()
                    .matches("[0-9a-f]{32}"),
                () -> assertThat(logEvents.getFirst().getMDCPropertyMap().get("spanId")).as("spanId")
                    .isNotBlank()
                    .matches("[0-9a-f]{16}"));

        logger.detachAppender(listAppender);
        listAppender.stop();
    }

}