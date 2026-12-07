# Architecture

```mermaid
flowchart LR
    Client["Internet shop"] -->|HTTPS / JSON| Controller["REST Controller"]
    Controller --> Validator["Bean Validation"]
    Validator --> UseCase["ClassifyReviewUseCase"]

    subgraph Domain["Domain"]
      Policy["CriticalReviewPolicy"]
      ModelPort["SentimentModelPort"]
      ReviewPort["ReviewRepositoryPort"]
      OutboxPort["QualityOutboxPort"]
    end

    UseCase --> Policy
    UseCase --> ModelPort
    UseCase --> ReviewPort

    ModelPort -.implemented by.-> ModelAdapter["Demo / Serialized Model Adapter"]
    ReviewPort -.implemented by.-> JdbcReview["JDBC Review Repository"]
    OutboxPort -.implemented by.-> JdbcOutbox["JDBC Outbox Adapter"]

    JdbcReview --> DB[("H2 / PostgreSQL")]
    JdbcOutbox --> DB
    Dispatcher["Infrastructure Scheduler / Outbox Dispatcher"] --> OutboxPort
    Dispatcher --> Delivery["HTTP Quality Adapter"]
    Delivery -->|HTTPS / JSON| Quality["Quality Service"]
    UseCase --> Audit["SLF4J Audit Adapter"]
    UseCase --> Metrics["Micrometer Adapter"]
```

## Layer responsibilities

- **Domain:** review models, sentiment values, criticality policy and outbound ports.
- **Application:** use case orchestration and scheduled Outbox dispatch.
- **Inbound adapter:** REST endpoint, JSON DTO validation and HTTP error mapping.
- **Outbound adapters:** model loading/inference, JDBC persistence, HTTP delivery, audit logging and metrics.
- **Infrastructure:** Spring Boot startup, configuration binding, database schema, dependency wiring and scheduled Outbox Dispatcher.

## Reliability decisions

- The review result and critical notification event are persisted in the same database transaction.
- Critical notifications are delivered asynchronously by the Outbox Dispatcher.
- Failed deliveries are retried with exponential backoff; exhausted events are marked `DEAD`.
- `reviewId` is used as the idempotency key for the receiving quality service.
- The API returns `202 Accepted` for critical reviews after the Outbox event is committed and `200 OK` for non-critical reviews.
