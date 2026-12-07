# Layered Architecture

Схемы разделены: первая показывает четыре слоя и зависимости, вторая — соответствие проблем прототипа архитектурным решениям. Подписи внутри блоков намеренно короткие; пояснения приведены под схемами.

## 1. Основная схема слоёв

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontSize":"18px","fontFamily":"Arial"},"flowchart":{"nodeSpacing":42,"rankSpacing":64,"curve":"linear"}}}%%
flowchart LR
    subgraph ENTRY["1. Вход"]
        direction TB
        REST["REST Controller"]
        VALID["Request Validator"]
        REST --> VALID
    end

    subgraph BUSINESS["2. Бизнес-логика"]
        direction TB
        UC["ProcessReviewUseCase"]
        POLICY["CriticalityPolicy"]
        IDEM["Idempotency Check"]
        UC --> POLICY
        UC --> IDEM
    end

    subgraph PORTS["3. Порты — интерфейсы"]
        direction TB
        MODEL_PORT["SentimentModelPort"]
        REVIEW_PORT["ReviewRepositoryPort"]
        OUTBOX_PORT["OutboxPort"]
        LOGGER_PORT["LoggerPort"]
        METRICS_PORT["MetricsPort"]
    end

    subgraph ADAPTERS["4. Адаптеры — реализации"]
        direction TB
        MODEL_ADAPTER["ModelHttpAdapter"]
        REVIEW_ADAPTER["PostgresReviewAdapter"]
        OUTBOX_ADAPTER["OutboxAdapter"]
        LOGGER_ADAPTER["SafeJsonLogger"]
        METRICS_ADAPTER["PrometheusAdapter"]
        CONFIG["ConfigProvider"]
    end

    VALID --> UC
    UC --> MODEL_PORT
    UC --> REVIEW_PORT
    UC --> OUTBOX_PORT
    UC --> LOGGER_PORT
    UC --> METRICS_PORT

    MODEL_ADAPTER -.->|"implements"| MODEL_PORT
    REVIEW_ADAPTER -.->|"implements"| REVIEW_PORT
    OUTBOX_ADAPTER -.->|"implements"| OUTBOX_PORT
    LOGGER_ADAPTER -.->|"implements"| LOGGER_PORT
    METRICS_ADAPTER -.->|"implements"| METRICS_PORT

    CONFIG -.-> MODEL_ADAPTER
    CONFIG -.-> LOGGER_ADAPTER

    classDef entry fill:#eaf2ff,stroke:#3167a8,stroke-width:2px,color:#17365d;
    classDef business fill:#fff4df,stroke:#b7791f,stroke-width:2px,color:#744210;
    classDef port fill:#f1eaff,stroke:#805ad5,stroke-width:2px,color:#44337a;
    classDef adapter fill:#e8f7ee,stroke:#27834a,stroke-width:2px,color:#1c4532;
    class REST,VALID entry;
    class UC,POLICY,IDEM business;
    class MODEL_PORT,REVIEW_PORT,OUTBOX_PORT,LOGGER_PORT,METRICS_PORT port;
    class MODEL_ADAPTER,REVIEW_ADAPTER,OUTBOX_ADAPTER,LOGGER_ADAPTER,METRICS_ADAPTER,CONFIG adapter;
```

## 2. Как архитектура устраняет проблемы прототипа

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontSize":"18px","fontFamily":"Arial"},"flowchart":{"nodeSpacing":55,"rankSpacing":75,"curve":"linear"}}}%%
flowchart LR
    P1["Проблема №1<br/>Модель загружается<br/>на каждый запрос"]
    P2["Проблема №2<br/>Пути зашиты<br/>в исходный код"]
    P3["Проблема №3<br/>В логи попадает<br/>текст и персональные данные"]

    S1["Model Adapter<br/>Загрузка модели<br/>один раз при старте"]
    S2["ConfigProvider<br/>ENV / Secret Manager"]
    S3["SafeJsonLogger<br/>Allowlist полей<br/>без текста и PII"]

    P1 --> S1
    P2 --> S2
    P3 --> S3

    classDef problem fill:#fff0f0,stroke:#b42318,stroke-width:2px,color:#7a271a;
    classDef solution fill:#e8f7ee,stroke:#27834a,stroke-width:2px,color:#1c4532;
    class P1,P2,P3 problem;
    class S1,S2,S3 solution;
```

## 3. Ответственность слоёв

| Слой | Компоненты | Ответственность |
|---|---|---|
| Вход | REST Controller, Request Validator | HTTP, DTO, проверка обязательных полей, длины текста и рейтинга |
| Бизнес-логика | ProcessReviewUseCase, CriticalityPolicy, Idempotency Check | Сценарий обработки, правило критичности, защита от повторной обработки |
| Порты | SentimentModelPort, ReviewRepositoryPort, OutboxPort, LoggerPort, MetricsPort | Контракты зависимостей бизнес-слоя |
| Адаптеры | ModelHttpAdapter, PostgresReviewAdapter, OutboxAdapter, SafeJsonLogger, PrometheusAdapter | Вызов модели, хранение, доставка, логирование и метрики |

## 4. Порядок обработки

1. REST Controller принимает запрос и передаёт DTO валидатору.
2. Request Validator проверяет `reviewId`, `text`, `rating` и `receivedAt`.
3. Use Case проверяет идемпотентность по `reviewId`.
4. Use Case вызывает `SentimentModelPort`; адаптер обращается к Model Adapter.
5. `CriticalityPolicy` независимо от тональности определяет критичность: рейтинг 1–2 — `CRITICAL`, 3–5 — `NOT_CRITICAL`.
6. Результат сохраняется через `ReviewRepositoryPort`; для Critical событие Outbox записывается в той же транзакции.
7. Для Critical API возвращает `202 Accepted`; для NOT_CRITICAL — `200 OK`.
8. Outbox Dispatcher доставляет Critical в службу качества и фиксирует статус только после ACK.

## 5. Порты и реализации

| Порт | Реализация |
|---|---|
| `SentimentModelPort` | `ModelHttpAdapter` |
| `ReviewRepositoryPort` | `PostgresReviewAdapter` |
| `OutboxPort` | `OutboxAdapter` |
| `LoggerPort` | `SafeJsonLogger` |
| `MetricsPort` | `PrometheusAdapter` |

Зависимости Use Case направлены к интерфейсам. Замена конкретной библиотеки, хранилища или протокола не требует изменения бизнес-правил.
