# C4 — Component Diagram (API Service)

Чтобы компоненты не сливались в одну мелкую схему, диаграмма разделена на две части: **бизнес-компоненты и интерфейсы портов**, затем **реализации портов и внешние зависимости**. Последовательность обработки вынесена в отдельные компактные sequence diagrams.

## 1. Бизнес-компоненты и порты

```mermaid
%%{init: {"c4":{"width":280,"height":110,"c4ShapeMargin":70,"c4ShapePadding":30,"c4ShapeInRow":3,"c4BoundaryInRow":1,"componentFontSize":18,"external_componentFontSize":18,"containerFontSize":18,"external_containerFontSize":18,"container_dbFontSize":18,"external_container_dbFontSize":18,"systemFontSize":18,"boundaryFontSize":18,"messageFontSize":16,"wrap":true}}}%%
C4Component
    title API Service — бизнес-компоненты и порты
    UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")

    Container_Boundary(api, "API Service — Java / Spring Boot") {
        Component(controller, "REST Controller", "Spring MVC", "HTTP endpoint-ы")
        Component(validator, "Request Validator", "Bean Validation", "Проверка DTO")
        Component(usecase, "ProcessReviewUseCase", "Application Service", "Оркестрация сценария")
        Component(policy, "CriticalityPolicy", "Domain", "Правило рейтинга 1–2")
        Component(modelPort, "SentimentModelPort", "Interface", "predict(text)")
        Component(reviewPort, "ReviewRepositoryPort", "Interface", "find / save")
        Component(outboxPort, "OutboxPort", "Interface", "enqueue(event)")
        Component(loggerPort, "LoggerPort", "Interface", "safe log(event)")
        Component(metricsPort, "MetricsPort", "Interface", "counter / timer / gauge")
    }

    Rel(controller, validator, "1. validate()", "Java")
    Rel(controller, usecase, "2. execute()", "Java")
    Rel(usecase, policy, "3. evaluate(rating)", "Domain call")
    Rel(usecase, modelPort, "4. predict(text)", "Port")
    Rel(usecase, reviewPort, "5. find / save", "Port")
    Rel(usecase, outboxPort, "6. enqueue Critical", "Port")
    Rel(usecase, loggerPort, "7. log safe event", "Port")
    Rel(usecase, metricsPort, "8. record metrics", "Port")
```

## 2. Реализации портов и внешние зависимости

Каждый адаптер подписан именем интерфейса, который он реализует. Вызов Use Case к интерфейсу показан на первой диаграмме; здесь показана реализация и её инфраструктурная зависимость.

```mermaid
%%{init: {"c4":{"width":280,"height":110,"c4ShapeMargin":70,"c4ShapePadding":30,"c4ShapeInRow":3,"c4BoundaryInRow":1,"componentFontSize":18,"external_componentFontSize":18,"containerFontSize":18,"external_containerFontSize":18,"container_dbFontSize":18,"external_container_dbFontSize":18,"systemFontSize":18,"boundaryFontSize":18,"messageFontSize":16,"wrap":true}}}%%
C4Component
    title API Service — адаптеры и их зависимости
    UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")

    Container_Boundary(api, "API Service — реализации портов") {
        Component(modelAdapter, "ModelHttpAdapter", "SentimentModelPort", "HTTP-клиент модели")
        Component(reviewAdapter, "PostgresReviewAdapter", "ReviewRepositoryPort", "Чтение и сохранение результата")
        Component(outboxAdapter, "OutboxAdapter", "OutboxPort", "Запись события в транзакции")
        Component(loggerAdapter, "SafeJsonLogger", "LoggerPort", "Allowlist; без текста и PII")
        Component(metricsAdapter, "PrometheusAdapter", "MetricsPort", "Счётчики и таймеры")
    }

    Container_Ext(modelService, "Model Adapter Service", "Java", "Загружает sentiment_v1.bin при старте")
    ContainerDb_Ext(db, "Review DB + Outbox", "PostgreSQL", "Результаты и события")
    ContainerDb_Ext(logStorage, "Log Storage", "Loki / ELK", "Безопасные JSON-логи")
    System_Ext(monitoring, "Monitoring", "Prometheus / Grafana")

    Rel(modelAdapter, modelService, "POST /internal/v1/predict", "HTTP / JSON + mTLS")
    Rel(reviewAdapter, db, "Read / write", "JDBC / TLS")
    Rel(outboxAdapter, db, "Insert in same transaction", "JDBC / TLS")
    Rel(loggerAdapter, logStorage, "Send JSON events", "OTLP / HTTP")
    Rel(monitoring, metricsAdapter, "Scrape metrics", "HTTP / Prometheus")
```

## 3. Последовательность синхронной обработки

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontSize":"18px","fontFamily":"Arial"},"sequence":{"actorFontSize":18,"messageFontSize":18,"noteFontSize":16,"actorMargin":55,"messageMargin":35,"noteMargin":12}}}%%
sequenceDiagram
    autonumber
    participant Shop as Магазин
    participant API as REST API
    participant UC as Use Case
    participant ML as Model Adapter
    participant Rule as CriticalityPolicy
    participant DB as PostgreSQL

    Shop->>API: POST /api/v1/reviews
    API->>API: Валидация DTO
    API->>UC: execute(command)
    UC->>DB: Проверить reviewId

    alt Повтор с тем же содержимым
        DB-->>UC: Сохранённый результат
        UC-->>API: Идемпотентный ответ
    else Новый отзыв
        UC->>ML: predict(text)
        ML-->>UC: sentiment + modelVersion
        UC->>Rule: evaluate(rating)
        Rule-->>UC: CRITICAL / NOT_CRITICAL
        UC->>DB: Сохранить результат
        opt Если CRITICAL
            UC->>DB: INSERT Outbox event
        end
        DB-->>UC: COMMIT
        UC-->>API: Результат обработки
    end

    alt CRITICAL
        API-->>Shop: 202 Accepted
    else NOT_CRITICAL
        API-->>Shop: 200 OK
    end
```

## 4. Последовательность асинхронной доставки

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontSize":"18px","fontFamily":"Arial"},"sequence":{"actorFontSize":18,"messageFontSize":18,"noteFontSize":16,"actorMargin":65,"messageMargin":40}}}%%
sequenceDiagram
    autonumber
    participant Worker as Outbox Dispatcher
    participant DB as PostgreSQL
    participant QS as Служба качества

    Worker->>DB: Получить PENDING событие
    DB-->>Worker: Outbox event
    Worker->>QS: POST Critical + Idempotency-Key
    QS-->>Worker: ACK
    Worker->>DB: Установить DELIVERED
    DB-->>Worker: COMMIT

    Note over Worker,DB: При временной ошибке — retry;<br/>событие не удаляется до ACK
```

## 5. Ответственность компонентов

| Компонент | Ответственность |
|---|---|
| REST Controller | HTTP, DTO, коды ответа |
| Request Validator | Обязательные поля, длина текста, рейтинг 1–5 |
| ProcessReviewUseCase | Идемпотентность, вызов модели, сохранение, Outbox |
| CriticalityPolicy | `rating 1–2 => CRITICAL`, `rating 3–5 => NOT_CRITICAL` |
| SentimentModelPort | Абстракция ML-классификации |
| ReviewRepositoryPort | Абстракция чтения и сохранения результата |
| OutboxPort | Абстракция создания события доставки |
| LoggerPort / SafeJsonLogger | Безопасное техническое журналирование |
| MetricsPort / PrometheusAdapter | Метрики API, inference и очереди |

## 6. Порядок и правила реализации

1. Controller вызывает Validator, затем Use Case.
2. Use Case проверяет `reviewId`; повтор с тем же payload возвращает прежний результат, с другим payload — `409 Conflict`.
3. Use Case вызывает `SentimentModelPort`; конкретная реализация — `ModelHttpAdapter`.
4. Критичность рассчитывается доменным правилом и не зависит от тональности ML.
5. Результат и Outbox-событие для Critical фиксируются одной транзакцией.
6. Outbox Dispatcher работает асинхронно и отмечает доставку только после ACK.
7. Все реализации подключаются через Dependency Injection; бизнес-слой не импортирует инфраструктурные библиотеки.
