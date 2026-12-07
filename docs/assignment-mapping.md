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

Автоматические тесты находятся в `src/test/java` и разделены по уровням.

**Unit-тесты:**
- границы критического рейтинга и корректность причины критичности;
- веса демо-модели, регистр, пунктуация, неизвестные слова и порог тональности;
- загрузка сериализованной модели, проверка содержимого и отказ от посторонних классов;
- сценарий классификации, формирование SHA-256 fingerprint и Outbox notification;
- идемпотентность, конфликт `reviewId` и конкурентная вставка;
- отсутствие сохранения при ошибке модели;
- аудит, метрики и предупреждение для текста без букв;
- успешная доставка Outbox, повтор с backoff и dead-letter.

**Интеграционные тесты:**
- HTTP 200/202, 400 и 409;
- валидация `reviewId`, `rating`, `text` и некорректного JSON;
- сквозной запрос через реальный HTTP-порт с проверкой UTF-8;
- сохранение результата и Outbox-события через JDBC;
- атомарный rollback, если запись Outbox не удалась;
- выборка событий Outbox, увеличение attempts, повторная отправка и dead-letter;
- привязка настроек из `application.yml`.

Запуск всего набора: `mvn clean test`.
