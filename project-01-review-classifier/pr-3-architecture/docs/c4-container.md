# C4 — Container Diagram

Диаграмма показывает только развёртываемые части системы и внешние системы. Внутренние компоненты API Service вынесены в `c4-component.md`.

## Контейнеры и внешние системы

```mermaid
%%{init: {"c4":{"width":280,"height":110,"c4ShapeMargin":70,"c4ShapePadding":30,"c4ShapeInRow":2,"c4BoundaryInRow":1,"personFontSize":18,"external_personFontSize":18,"containerFontSize":18,"container_dbFontSize":18,"systemFontSize":18,"external_systemFontSize":18,"boundaryFontSize":18,"messageFontSize":16,"wrap":true}}}%%
C4Container
    title Контейнерная архитектура сервиса обработки отзывов
    UpdateLayoutConfig($c4ShapeInRow="2", $c4BoundaryInRow="1")

    Person(client, "Интернет-магазин", "Отправляет отзывы")

    System_Boundary(system, "Система обработки отзывов") {
        Container(api, "API Service", "Java / Spring Boot", "REST API и бизнес-сценарий")
        Container(model, "Model Adapter", "Java service", "Inference; модель загружается при старте")
        ContainerDb(db, "Review DB + Outbox", "PostgreSQL", "Результаты, статусы и события доставки")
        Container(worker, "Outbox Dispatcher", "Java worker", "Доставка Critical, retry и ACK")
        ContainerDb(logs, "Log Storage", "Loki / ELK", "Структурированные JSON-логи")
    }

    System_Ext(quality, "Система службы качества", "Принимает критические отзывы и возвращает ACK")
    System_Ext(monitoring, "Monitoring", "Prometheus / Grafana")

    Rel(client, api, "Отправить отзыв", "HTTPS / JSON")
    Rel(api, model, "Классифицировать текст", "HTTP / JSON + mTLS")
    Rel(api, db, "Сохранить результат и Outbox", "JDBC / TLS")
    Rel(worker, db, "Прочитать Outbox; записать ACK", "JDBC / TLS")
    Rel(worker, quality, "Передать Critical", "HTTPS / JSON")
    Rel(api, logs, "Записать события", "OTLP / HTTP")
    Rel(model, logs, "Записать события inference", "OTLP / HTTP")
    Rel(worker, logs, "Записать события доставки", "OTLP / HTTP")
    Rel(monitoring, api, "Собирать метрики", "HTTP / Prometheus")
    Rel(monitoring, model, "Собирать метрики", "HTTP / Prometheus")
    Rel(monitoring, worker, "Собирать метрики", "HTTP / Prometheus")
```

## Контейнеры

| Контейнер | Назначение |
|---|---|
| API Service | Приём HTTP-запросов, валидация, Use Case, сохранение результата |
| Model Adapter | Загрузка `sentiment_v1.bin` один раз при старте экземпляра и выполнение inference |
| Review DB + Outbox | Хранение результата и события доставки в одной транзакции |
| Outbox Dispatcher | Асинхронная доставка Critical, повторные попытки, обработка ACK |
| Log Storage | Централизованное хранение технических JSON-событий без исходного текста отзыва |

## Внешние системы

- **Интернет-магазин** — клиент API, передаёт отзывы по HTTPS/JSON.
- **Система службы качества** — получатель критических отзывов; подтверждает приём через ACK.
- **Monitoring** — собирает метрики API, inference и очереди доставки.

## Протоколы и надёжность

| Связь | Протокол | Назначение |
|---|---|---|
| Интернет-магазин → API Service | HTTPS / JSON | Приём отзыва |
| API Service → Model Adapter | HTTP / JSON + mTLS | Классификация |
| API Service → PostgreSQL | JDBC / TLS | Сохранение результата и Outbox |
| Outbox Dispatcher → PostgreSQL | JDBC / TLS | Чтение событий, фиксация retry и ACK |
| Outbox Dispatcher → служба качества | HTTPS / JSON | Доставка Critical с ключом идемпотентности `reviewId` |
| Сервисы → Log Storage | OTLP / HTTP | Передача структурированных логов |
| Monitoring → сервисы | HTTP / Prometheus | Сбор метрик |

`ProcessReviewUseCase` не показан отдельным контейнером: это компонент внутри API Service, а не самостоятельный процесс развёртывания.
