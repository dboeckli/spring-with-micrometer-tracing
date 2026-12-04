# Spring Boot with Micrometer Tracing & OpenTelemetry

[![Maven Build](https://github.com/dboeckli/spring-with-micrometer-tracing/actions/workflows/maven-build.yml/badge.svg)](https://github.com/dboeckli/spring-with-micrometer-tracing/actions/workflows/maven-build.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=dboeckli_spring-with-micrometer-tracing&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=dboeckli_spring-with-micrometer-tracing)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=dboeckli_spring-with-micrometer-tracing&metric=coverage)](https://sonarcloud.io/summary/new_code?id=dboeckli_spring-with-micrometer-tracing)
[![Maintainability Rating](https://sonarcloud.io/api/project_badges/measure?project=dboeckli_spring-with-micrometer-tracing&metric=sqale_rating)](https://sonarcloud.io/summary/new_code?id=dboeckli_spring-with-micrometer-tracing)
[![Reliability Rating](https://sonarcloud.io/api/project_badges/measure?project=dboeckli_spring-with-micrometer-tracing&metric=reliability_rating)](https://sonarcloud.io/summary/new_code?id=dboeckli_spring-with-micrometer-tracing)
[![Security Rating](https://sonarcloud.io/api/project_badges/measure?project=dboeckli_spring-with-micrometer-tracing&metric=security_rating)](https://sonarcloud.io/summary/new_code?id=dboeckli_spring-with-micrometer-tracing)

Demo application based on **Spring Boot 4.1** (Java 25) that exports distributed **traces, metrics, and logs**
with **Micrometer** and **OpenTelemetry** over **OTLP**. The backends are **Jaeger** and **Zipkin** (traces),
**Prometheus** (metrics), and the **Elastic Stack** (Elastic APM, Elasticsearch, Kibana) for traces, metrics, and
logs. A Docker Compose setup starts the entire observability stack.

## Observability / Monitoring Setup

This project ships a complete observability setup with **OpenTelemetry** and multiple backends.
See also: [OpenTelemetry for Spring](https://last9.io/blog/opentelemetry-for-spring/).

### Architecture Overview

#### Traces

Notes:

- Traces are sent to **Jaeger**, **Zipkin**, and **Elastic APM**
- Elastic APM writes traces **to Elasticsearch**
- Kibana visualizes traces from Elasticsearch (if enabled)

```mermaid
flowchart TD
    APP["Application (spring-with-micrometer-tracing)<br/>opentelemetry-spring-boot-starter"]
    COLLECTOR["OTEL COLLECTOR<br/>(otel-collector)"]
    JAEGER["JAEGER<br/>jaeger:4317"]
    ZIPKIN["ZIPKIN<br/>zipkin:9411"]
    APM["ELASTIC APM SERVER<br/>apm-server:8200"]
    ES["ELASTICSEARCH<br/>localhost:9200"]
    KIBANA["KIBANA<br/>localhost:5601"]

    APP -->|"Push OTLP (Traces)"| COLLECTOR
    COLLECTOR -->|"Push Traces"| JAEGER
    COLLECTOR -->|"Push Traces"| ZIPKIN
    COLLECTOR -->|"Push Traces"| APM
    APM -->|"Push Traces"| ES
    ES -->|"visualizes"| KIBANA
```

#### Metrics

Notes:

- Metrics are sent to Prometheus **and** Elastic APM
- Elastic APM writes to Elasticsearch.
- Prometheus scrapes (pulls) this data from the collector.
- Kibana visualizes data from Elasticsearch.

```mermaid
flowchart TD
    APP["Application (spring-with-micrometer-tracing)<br/>opentelemetry-spring-boot-starter"]
    COLLECTOR["OTEL COLLECTOR<br/>(otel-collector)<br/>Metrics Exporter: otel-collector:8889"]
    PROM["PROMETHEUS<br/>localhost:9090<br/>scrapes 8889 (collector)"]
    APM["ELASTIC APM SERVER<br/>apm-server:8200"]
    ES["ELASTICSEARCH<br/>localhost:9200"]
    KIBANA["KIBANA<br/>localhost:5601"]

    APP -->|"Push OTLP (Metrics)"| COLLECTOR
    COLLECTOR -->|"Push OTLP (Metrics)"| APM
    PROM -->|"Pull OTLP (Metrics)"| COLLECTOR
    APM -->|"Push Metrics"| ES
    ES -->|"visualizes"| KIBANA
```

#### Logs

```mermaid
flowchart TD
    APP["Application (spring-with-micrometer-tracing)<br/>opentelemetry-spring-boot-starter"]
    COLLECTOR["OTEL COLLECTOR<br/>(otel-collector)"]
    ES["ELASTICSEARCH<br/>localhost:9200"]
    KIBANA["KIBANA<br/>localhost:5601"]

    APP -->|"Push OTLP (Logs)"| COLLECTOR
    COLLECTOR -->|"Push OTLP (Logs)"| ES
    ES -->|"visualizes"| KIBANA
```

**App → OTel Collector**

The Spring Boot application exports **traces, metrics, and logs** over **OTLP HTTP** to the OTel Collector:

- OTLP HTTP endpoint of the app: `http://localhost:4318` (as seen from the host).
- Port mapping forwards this to the collector container (`otel-collector:4318`).

**OTel Collector → Backends**

The collector distributes the telemetry data as follows:

- **Traces**
  - → Jaeger (`jaeger:4317`)
  - → Zipkin (`zipkin:9411`)
  - → Elastic APM Server (`apm-server:8200`, OTLP HTTP)
- **Metrics**
  - → Prometheus exporter (`otel-collector:8889`), which Prometheus scrapes.
  - → Elastic APM Server (`apm-server:8200`, OTLP HTTP)
- **Logs**
  - → Elasticsearch (`elasticsearch:9200`), visualized via Kibana.

**Prometheus → OTel Collector**

Prometheus connects exclusively to the **collector**:

- scrape target: `otel-collector:8889`
- the application itself is **not** scraped directly via `/actuator/prometheus`.

### Services and UIs

The following UIs are available:

- **Prometheus** – metrics
  - URL: `http://localhost:9090`
  - Under `Status → Targets`, `otel-collector` should appear as "UP".
- **Jaeger** – traces
  - URL: `http://localhost:16686`
  - Search for services such as `spring-with-micrometer-tracing`.
- **Zipkin** – traces (alternative UI)
  - URL: `http://localhost:9411`
- **Elasticsearch + Kibana** – logs and (depending on APM configuration) metrics/traces
  - Elasticsearch: `http://localhost:9200`
  - Kibana: `http://localhost:5601`
    - Stack Management → Data views → APM
    - Search index pattern: `traces-apm*,apm-*,traces-*.otel-*,logs-apm*,apm-*,logs-*.otel-*,metrics-apm*,apm-*,metrics-*.otel-*`
- **Elastic APM Server** – OTLP endpoint for APM
  - OTLP HTTP: `http://localhost:8200` (mapped to `apm-server:8200` via port mapping)

## Sandbox (local dev environment)

The sandbox is provisioned by the opencode-sandbox-kit and runs as a Docker container. It mounts this
repo, starts the agent, and connects the IntelliJ MCP server.

Allow the kit source (GitHub without cloning):

```powershell
sbx settings set kit.allowedSources --% "[\"docker.io/\",\"github.com/dboeckli/\",\"codeberg.org/dboeckli/\"]"
```

Start a new sandbox:

```powershell
sbx run docker.io/domboeckli/sbx-opencode:latest `
    --skills=off `
    --static-mcp idea,k8s,docker `
    . `
    "C:\development\maven-repo:ro"
```

## Credits

Many thanks to **John Thompson** ([@springframeworkguru](https://github.com/springframeworkguru), [springframework.guru](https://springframework.guru))
for his excellent Spring Framework / Spring Boot courses on Udemy.
