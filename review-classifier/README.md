# Review Classifier — вариант 1

HTTP-микросервис на Java 17 + Spring Boot для классификации тональности отзывов интернет-магазина и выделения критических отзывов.

## Бизнес-правило

- Тональность (`positive` / `negative`) рассчитывается моделью по тексту.
- Критичность определяется независимо от тональности: рейтинг 1–2 → `CRITICAL`; рейтинг 3–5 → `NOT_CRITICAL`.
- Для критического отзыва событие создаётся в Outbox в одной транзакции с сохранением результата.
- `202 Accepted` означает, что критический отзыв сохранён и поставлен в очередь доставки.
- `200 OK` означает, что некритический отзыв обработан, дополнительная маршрутизация не нужна.

## Важное замечание о модели

В предоставленном задании есть исходный Java-код, но нет бинарного файла `sentiment_v1.bin`. Поэтому проект по умолчанию использует `demo`-адаптер с небольшим словарём весов из `application.yml`. Он демонстрирует архитектуру и API, но **не является исходной обученной моделью и не подтверждает Accuracy 89%**.

Когда будет получен доверенный `sentiment_v1.bin` формата Java-сериализованной `HashMap<String, Double>`, можно включить адаптер реальной модели через `REVIEW_MODEL_TYPE=serialized` и `MODEL_PATH`.

## Архитектура

- `domain` — модели, бизнес-правило критичности и порты.
- `application` — сценарий `ClassifyReviewUseCase`.
- `infrastructure/scheduling` — планировщик Outbox Dispatcher.
- `adapters/inbound/http` — REST API, DTO, валидация и обработка ошибок.
- `adapters/outbound` — модель, JDBC, HTTP-доставка, аудит и метрики.
- `infrastructure` — Spring Boot, конфигурация и подключение зависимостей.

Схема: [docs/architecture.md](docs/architecture.md).

## Требования

- JDK 17 или новее
- Maven 3.9+
- Для локального запуска используется H2 file database (создаётся автоматически).
- Для production-подключения поддержан PostgreSQL через JDBC environment variables.

## Запуск

В корне проекта:

```bash
mvn clean test
mvn spring-boot:run
```

Либо соберите jar:

```bash
mvn clean package
java -jar target/review-classifier-1.0.0.jar
```

Сервер по умолчанию слушает `http://localhost:8080`.

## API

### POST `/api/v1/reviews/classify`

Пример критического отзыва:

```bash
curl -i -X POST http://localhost:8080/api/v1/reviews/classify \
  -H "Content-Type: application/json" \
  -d '{
    "reviewId": "review-001",
    "rating": 1,
    "text": "Товар пришёл с браком и сломался через день"
  }'
```

Ожидаемый пример ответа `202 Accepted`:

```json
{
  "reviewId": "review-001",
  "sentiment": "negative",
  "score": -4.5,
  "critical": true,
  "criticalReason": "LOW_RATING",
  "qualityNotificationStatus": "QUEUED",
  "modelVersion": "sentiment_v1-demo",
  "processedAt": "2026-12-07T10:15:00Z"
}
```

Пример некритического отзыва:

```bash
curl -i -X POST http://localhost:8080/api/v1/reviews/classify \
  -H "Content-Type: application/json" \
  -d '{
    "reviewId": "review-002",
    "rating": 5,
    "text": "Хороший товар, отличное качество"
  }'
```

Для некритического отзыва возвращается `200 OK`, `critical: false` и `qualityNotificationStatus: NOT_REQUIRED`.

### Кодировка запроса

Тело запроса — JSON в **UTF-8**. Клиент, который отправляет кириллицу в однобайтовой кодировке, портит текст ещё до сервера: сервер получает `"text": "????? ?????? ? ..."`, ни одно слово не совпадает со словарём, и `score` закономерно равен `0.0` при `sentiment: negative`. Тело с действительно невалидными UTF-8 байтами отклоняется с `400 INVALID_JSON`; текст без единой буквы помечается в логе предупреждением `review_text_has_no_letters`.

Windows PowerShell 5.1 по умолчанию кодирует строковое тело в ASCII, если в `Content-Type` нет `charset`, поэтому для него обязательно указывайте кодировку:

```powershell
Invoke-RestMethod -Uri http://localhost:8080/api/v1/reviews/classify -Method Post `
  -ContentType 'application/json; charset=utf-8' `
  -Body '{"reviewId":"review-003","rating":1,"text":"Товар пришёл с браком и сломался через день"}'
```

Либо передавайте тело из файла в UTF-8 (`curl.exe`, а не алиас `curl` из PowerShell):

```powershell
curl.exe -i -X POST http://localhost:8080/api/v1/reviews/classify -H "Content-Type: application/json" --data-binary "@request.json"
```

### Ошибки

| HTTP | Код | Значение |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Пустое поле, рейтинг вне 1–5 или превышена длина |
| 400 | `INVALID_JSON` | Некорректный JSON |
| 409 | `IDEMPOTENCY_CONFLICT` | Тот же `reviewId` отправлен с другим содержимым |
| 503 | `MODEL_UNAVAILABLE` | Модель недоступна |
| 500 | `INTERNAL_ERROR` | Непредвиденная внутренняя ошибка |

### Правила валидации

- `reviewId`: обязательный, 1–128 символов.
- `rating`: целое число от 1 до 5.
- `text`: обязательный, 1–5000 символов.

## Передача критических отзывов в службу качества

Для включения реальной HTTP-доставки укажите URL внешнего сервиса:

```bash
export QUALITY_SERVICE_URL="https://quality.example.internal/api/v1/critical-reviews"
```

Outbox Dispatcher отправляет JSON по HTTP POST и передаёт `Idempotency-Key: reviewId`. Успешной считается доставка только после ответа 2xx. При временной ошибке выполняются повторные попытки с экспоненциальной задержкой. Пока URL не настроен, события остаются в БД со статусом `PENDING` и не теряются при перезапуске приложения.

**SLA 15 минут зависит от доступности и производительности внешней системы качества.** В этом репозитории нет реального адреса внешней системы, поэтому для проверки фактической доставки потребуется тестовый или предоставленный преподавателем endpoint.

## Конфигурация

Все изменяемые параметры находятся в `src/main/resources/application.yml` и могут быть переопределены переменными окружения.

| Переменная | По умолчанию | Назначение |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP-порт |
| `DB_PATH` | `./data/reviews` | Файл локальной H2 БД |
| `REVIEW_MODEL_TYPE` | `demo` | `demo` или `serialized` |
| `MODEL_PATH` | `./models/sentiment_v1.bin` | Путь к бинарной модели |
| `MODEL_VERSION` | `sentiment_v1` | Версия модели |
| `SENTIMENT_THRESHOLD` | `0.0` | Порог тональности |
| `CRITICAL_MAX_RATING` | `2` | Максимальный критический рейтинг |
| `QUALITY_SERVICE_URL` | пусто | URL API службы качества |
| `QUALITY_SLA_MINUTES` | `15` | Целевое время доставки |
| `QUALITY_MAX_ATTEMPTS` | `10` | Максимум попыток доставки |

Для PostgreSQL задайте `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_DRIVER=org.postgresql.Driver`, `SPRING_DATASOURCE_USERNAME` и `SPRING_DATASOURCE_PASSWORD`.

## Безопасность и ограничения

- Исходный текст отзыва не выводится в технические логи. По умолчанию Spring Boot / Logback пишет в stdout; в контейнерной среде вывод собирается лог-агентом.
- Критический текст хранится в Outbox для последующей передачи службе качества; доступ к БД должен быть ограничен.
- Для production следует включить TLS, авторизацию сервис-к-сервису и секреты через Secret Manager.
- Java-сериализация используется только для совместимости с форматом прототипа. Загружать можно только доверенный файл модели; `ObjectInputFilter` ограничивает допустимые классы.
- Демо-словарь не является ML-моделью и не имеет подтверждённой точности 89%.
- Для нескольких экземпляров PostgreSQL рекомендуется дополнительно проверить конкурентное claim-поведение Outbox и настроить миграции схемы (например, Flyway).

## Тесты

В проект включены:
- unit-тесты правила критичности;
- unit-тесты демо-модели (веса словаря, регистр, пунктуация, отсутствие известных слов, пустой текст);
- сквозные тесты классификации через реальный HTTP-сервер с UTF-8 телами (score `-4.5` / `5.3` и др.);
- интеграционные тесты HTTP API;
- проверка 200/202, 400, 409;
- проверка идемпотентности и записи Outbox.

Запуск:

```bash
mvn test
```

## Наблюдаемость

Spring Boot Actuator предоставляет:
- `/actuator/health`
- `/actuator/metrics`
- `/actuator/prometheus`

Аудит классификации записывается через SLF4J/Logback без исходного текста отзыва.
