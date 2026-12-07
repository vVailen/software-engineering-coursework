# Соответствие реализации требованиям практического задания

Этот документ помогает проверить, где в проекте реализован каждый пункт задания.

## Часть 1. Clean Code

| Требование | Реализация |
|---|---|
| Убрать hardcode и magic numbers | `infrastructure/config/ReviewProperties.java`, `src/main/resources/application.yml`, `.env.example` |
| Вынести пути модели и настройки | `MODEL_PATH`, `DB_PATH`, `SERVER_PORT`, `SENTIMENT_THRESHOLD`, `CRITICAL_MAX_RATING`, `QUALITY_SLA_MINUTES` |
| Разделить ответственность | Отдельные классы Controller, Use Case, Model Adapter, Repository Adapter, Audit Adapter и Outbox Dispatcher |
| Корректная обработка ошибок | `GlobalExceptionHandler`, `DuplicateReviewException`, `ReviewConflictException`, `ModelUnavailableException` |
| Безопасное управление ресурсами | `SerializedMapSentimentModelAdapter` использует `try-with-resources` для `ObjectInputStream` |
| Удалить отладочный мусор | В Java-коде нет `System.out.println` и вывода исходного текста отзыва; используется SLF4J / Logback |

## Часть 2. Слоистая архитектура

| Слой из задания | Реализация |
|---|---|
| Domain | `domain/model`, `domain/service`, `domain/port` |
| Application / Use Cases | `application/usecase/ClassifyReviewUseCase.java` |
| Inbound Adapters | `adapters/inbound/http` |
| Outbound Adapters | `adapters/outbound/model`, `persistence`, `quality`, `logging`, `metrics` |
| Infrastructure | `infrastructure/config`, `infrastructure/scheduling`, Spring Boot startup, `schema.sql` |

Бизнес-сценарий зависит от интерфейсов портов, а не от JDBC, HTTP-клиента или конкретной реализации модели.

## Часть 3. HTTP-сервер

| Требование | Реализация |
|---|---|
| POST JSON endpoint | `POST /api/v1/reviews/classify` в `ReviewController` |
| Валидация входа | `ReviewRequest`: reviewId 1–128, rating 1–5, text 1–5000 |
| JSON-ответ | `ReviewResponse` |
| Ошибка 400 | Невалидный JSON или поля |
| Ошибка 409 | Повторный reviewId с другим содержимым |
| Ошибка 500 | Единый безопасный обработчик непредвиденных ошибок |
| Потокобезопасность | Хранение выполняется через JDBC и транзакции; Outbox claim выполняется условным UPDATE |
| Безопасная доставка | Событие Outbox сохраняется в одной транзакции с результатом; worker повторяет временно неуспешную доставку |
| Безопасная запись | Нет конкурентной перезаписи лог-файла; используется транзакционное хранилище и SLF4J |

## Проверки

Автоматические тесты находятся в `src/test/java`:

- границы критического рейтинга;
- HTTP 202 для критического отзыва;
- HTTP 200 для некритического отзыва;
- HTTP 400 для некорректной оценки и отсутствующего rating;
- идемпотентный повтор;
- HTTP 409 при повторном reviewId с другим содержимым;
- создание записи Outbox для критического отзыва.

Запуск тестов: `mvn clean test`.
