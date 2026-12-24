# Observability: tracing, central logging and metrics

Every request gets one **trace id**. The id travels from the API Gateway through every service the request touches, and appears in three places:
- the **traces** (Tempo), which show the timing of each hop;
- the **logs** (Loki);
- the **error response** the client receives.

Everything is viewed in **Grafana**.

```mermaid
flowchart LR
    subgraph apps["Spring Boot apps (gateway + 6 services)"]
        app["Micrometer Tracing + OpenTelemetry<br/>ECS JSON logs on stdout"]
    end
    app -- "traces + metrics (OTLP HTTP :4318)" --> otel
    docker["Docker container logs"] --> alloy["Grafana Alloy"]
    app -. stdout .-> docker
    alloy -- "Loki push API" --> loki
    subgraph lgtm["lgtm container (grafana/otel-lgtm)"]
        otel["OpenTelemetry Collector"] --> tempo["Tempo (traces)"]
        otel --> prom["Prometheus (metrics)"]
        loki["Loki (logs)"]
        grafana["Grafana :3000"]
    end
    grafana --- tempo & loki & prom
```

## 1. Open it

Start the stack (`cd docker && docker compose up -d`), then open **http://localhost:3000** (no login; anonymous admin, development only).

| I want to… | In Grafana |
|---|---|
| See one request across services | **Explore → Tempo → Search**: pick a service, or paste a trace id from an `X-Trace-Id` header |
| Read logs | **Explore → Loki**, e.g. `{service_name="inventory-service"}` or `{level="ERROR"}` |
| Go from a log line to its trace | Expand the line and click **Trace: &lt;id&gt;** next to `trace_id` |
| Go from a trace to its logs | Click a span → **Logs for this span** |
| See request rates, errors and JVM memory | **Dashboards**: the bundled JVM and RED-metrics dashboards |

A client that reports an error can send its `traceId`. Paste it into Tempo's search to see exactly what happened.

## 2. Tracing

- **Library:** `spring-boot-starter-opentelemetry`, in the gateway and all 6 services. It uses Micrometer Observation with the OpenTelemetry bridge and exporter.
- **Propagation:** W3C `traceparent` headers.
  - The gateway starts the trace.
  - Spring Cloud Gateway forwards the header to the service it routes to.
  - inventory-service's `RestClient` sends it on to product-service. Builders created through `RestClientBuilderConfigurer` are instrumented automatically.
  - **Across RabbitMQ:** the outbox stores the request's `traceparent` with each event; the publisher's span continues it, `RabbitTemplate` puts it in the message headers, and notification-service's listener picks it up. An event and its email therefore belong to the trace of the request that caused them, even though they run about a second later.
- **What becomes a span:**
  - incoming HTTP requests;
  - Spring Security's filter chain and authorization checks;
  - outgoing HTTP calls;
  - the gateway's Redis rate-limit check (`evalsha`);
  - `@Scheduled` jobs, such as reservation expiry;
  - publishing an outbox event (`outbox publish <EventType>`), receiving it (`notification.events receive`) and sending the email (`send email <EventType>`).
- **Example**, `POST /api/admin/inventory` (one trace, 16 spans):
  ```
  api-gateway        http post                           695 ms
  api-gateway        evalsha (rate limiter, Redis)         1 ms
  inventory-service  http post /api/admin/inventory      684 ms
  inventory-service  http get  (→ product-service)       197 ms
  product-service    http get /api/admin/products/{id}    23 ms
  ```
- **Example**, `POST /api/orders/checkout` continues into the event and the email (one trace):
  ```
  api-gateway           http post /api/orders/checkout
  order-service         http post /api/orders/checkout       (+ calls to user-, product-, inventory-service)
  order-service         outbox publish OrderPlaced
  notification-service  notification.events receive
  notification-service  send email OrderPlaced
  ```
- **Noise filter:** `ObservationConfig` in the gateway and in user-, inventory-, order-, payment- and notification-service drops Eureka heartbeats and registry polls, and `/actuator` requests. Without it, every app would send about 4 useless traces a minute.
- **Settings** (each app's `application.yml`):

  | Property | Value | Env override |
  |---|---|---|
  | `management.tracing.sampling.probability` | `1.0`: keep every trace; use about `0.1` in production | `TRACING_SAMPLING_PROBABILITY` |
  | `management.opentelemetry.tracing.export.otlp.endpoint` | `${OTLP_ENDPOINT}/v1/traces` | `OTLP_ENDPOINT`: default `http://localhost:4318`; `http://lgtm:4318` in Docker |
  | `management.otlp.metrics.export.url` | `${OTLP_ENDPOINT}/v1/metrics`, every 30 s | same |

- **Tests:** Spring Boot disables trace export in `@SpringBootTest`, so tests never need the collector.

## 3. Trace id in responses

| Where | What the client sees |
|---|---|
| Every response through the gateway | `X-Trace-Id` header (`TraceIdResponseFilter`) |
| Every error body (RFC 9457), from the gateway or any service | a `traceId` field |

Example error body:
```json
{"type":"about:blank","title":"Not Found","status":404,"detail":"Product not found: x",
 "instance":"/api/products/x","traceId":"85e2cae9ea9e168cbc898756d7cc9423"}
```

- **Gateway:** reads the id from the WebFlux server observation.
- **Services:** read it from the logging MDC, via `TraceIdProblemAdvice` and the `writeProblem` helpers in `SecurityConfig`.
- **Same id everywhere:** the header and the body carry the same id, because the service continues the gateway's trace.

## 4. Central logging

1. **JSON logs:** in Docker, every Spring Boot app logs **one JSON object per line** in the ECS (Elastic Common Schema) format. It's switched on with `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` in `docker-compose.yml`. Outside Docker the logs stay human-readable, and Spring Boot still adds `[app,traceId,spanId]` to each line.
   ```json
   {"@timestamp":"2026-12-10T10:26:50.935Z","log":{"level":"INFO","logger":"com.shopsphere.inventory.service.InventoryService"},
    "service":{"name":"inventory-service"},"message":"Created inventory for product …",
    "traceId":"69d58b8b057e431b3e6b9917606dd45e","spanId":"…"}
   ```
2. **Collection:** **Grafana Alloy** (`docker/observability/alloy/config.alloy`) discovers all containers of the `shopsphere` Compose project through the Docker socket and tails their logs. That includes the databases and Redis.
3. **Processing:** for JSON lines, Alloy extracts:
   - `level` as a **label**, so you can query `{level="ERROR"}`;
   - `trace_id` and `span_id` as **structured metadata**. Trace ids are unique per request, so making them labels would overload Loki's index.

   Every stream also gets `service_name` (the Compose service name, which equals `spring.application.name`) and `container` labels.
4. **Storage:** Alloy pushes to Loki inside the lgtm container.
5. **Linking:** Grafana's bundled data sources already link the two directions:
   - **Loki → Tempo:** the `trace_id` field;
   - **Tempo → Loki:** `{service_name="<service.name>"} | trace_id="<id>"`.

**Why go through Docker's logs** instead of sending logs from the apps over OTLP:
- the apps need no logging dependency;
- a slow or down Loki can't slow them down;
- logs of a crashing app are still collected;
- databases and Redis are covered too.

## 5. Containers and ports

| Container | Image | Ports (localhost only) | Role |
|---|---|---|---|
| `lgtm` | `grafana/otel-lgtm:0.42.0` | 3000 Grafana, 4317/4318 OTLP | Collector, Tempo, Loki, Prometheus and Grafana in one image. Data is kept in the `lgtm-data` volume |
| `alloy` | `grafana/alloy:v1.22.1` | 12345 Alloy UI (pipeline health) | Ships container logs to Loki |

**Development only:** the lgtm image is meant for development (anonymous admin, single process, local disk), which is why its ports are bound to `127.0.0.1`. In production, run Tempo, Loki, Prometheus and Grafana separately (or use Grafana Cloud). Point `OTLP_ENDPOINT` at your collector and run Alloy as an agent on each host.

## 6. Running apps outside Docker

Start just the backend with `cd docker && docker compose up -d lgtm`. Apps started from the IDE send traces and metrics to `http://localhost:4318` by default.

Their logs are not shipped to Loki, because Alloy only reads Docker containers; read them in the console. If lgtm isn't running, the exporters log connection warnings but the apps work normally.

## 7. Not done yet

- **Database spans:** SQL and MongoDB queries don't show up as their own spans yet. Add `datasource-micrometer` for JDBC and a `MongoObservationCommandListener` for MongoDB.
- **Alerting:** there are no alert rules yet, for example on error rate or on 429s at the gateway.
- **Log retention:** the lgtm image keeps data on a local volume with no retention policy, which is fine for development.
