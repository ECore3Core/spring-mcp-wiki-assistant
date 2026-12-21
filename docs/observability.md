# Наблюдаемость Wiki Assistant: реализация и разбор

Реализованы четыре части: корреляция запросов, журнал событий, метрики и распределённые трассы. Изменения затрагивают MCPHost и MCPServer. Этот документ описывает код и ожидаемое поведение; приложения, Docker, сборка и тесты при подготовке изменений не запускались.

## 1. Зачем нужны три разных сигнала

Логи отвечают на вопрос «что произошло?»: модель запросила инструмент, сервер начал его выполнение, повторная попытка чтения завершилась успешно.

Метрики отвечают на вопросы «как часто?» и «сколько времени?»: число запросов, средняя длительность, ошибки, превышения лимитов. Они агрегируют много операций и не содержат историю конкретного диалога.

Трасса показывает последовательность и вложенность операций одного запроса: где выполнялся код, сколько времени заняла модель и сколько — MCP. Трасса состоит из span — отдельных измеренных участков работы.

```mermaid
flowchart LR
    Browser[Браузер] --> Host[MCPHost]
    Host --> Router[OpenRouter]
    Host --> Server[MCPServer]
    Host --> HostLogs[JSON-логи хоста]
    Server --> ServerLogs[JSON-логи сервера]
    Host --> HostMetrics[Actuator / Prometheus endpoint]
    Server --> ServerMetrics[Actuator / Prometheus endpoint]
    Host -->|OTLP, профиль observability| Jaeger[Jaeger]
    Server -->|OTLP, профиль observability| Jaeger
```

OpenRouter остаётся внешним сервисом. Мы измеряем обращение к его API, но не получаем его внутренние span и не видим внутренние этапы генерации модели.

## 2. Зависимости и конфигурация

В [сборку хоста](../MCPHost/build.gradle.kts) и [сборку сервера](../MCPServer/build.gradle.kts) добавлены:

| Зависимость | Назначение |
| --- | --- |
| `spring-boot-starter-actuator` | Диагностические endpoints и интеграция с Micrometer |
| `spring-boot-starter-opentelemetry` | Интеграция трассировки с OpenTelemetry и экспорт OTLP |
| `micrometer-registry-prometheus` | Представление метрик в формате для Prometheus |

Версии берутся из управления зависимостями Spring Boot. Отдельные версии Micrometer и OpenTelemetry в проекте не закрепляются.

Настройки находятся в [application.yaml хоста](../MCPHost/src/main/resources/application.yaml) и [application.yaml сервера](../MCPServer/src/main/resources/application.yaml). Используются готовые настройки Spring Boot; новые самописные конфигурационные поля для них не нужны.

- `management.endpoints.web.exposure.include`: доступны `health`, `metrics`, `prometheus`.
- `management.tracing.sampling.probability: 1.0`: локально выбираются все трассы.
- `management.tracing.export.otlp.enabled: false`: по умолчанию отправка в коллектор отключена, Jaeger для обычного запуска не нужен.
- `management.opentelemetry.tracing.export.otlp.endpoint`: адрес HTTP OTLP-приёмника, `http://localhost:4318/v1/traces`.
- `management.otlp.metrics.export.enabled: false`: метрики доступны через Actuator/Prometheus; они не отправляются в Jaeger, который используется здесь для трасс.
- `management.metrics.tags.application`: метрики помечаются именем приложения.
- `management.metrics.distribution.percentiles-histogram`: включены гистограммы основных длительных операций.
- `logging.structured.format.console: ecs`: логи в консоли представлены JSON.

Профили [хоста](../MCPHost/src/main/resources/application-observability.yaml) и [сервера](../MCPServer/src/main/resources/application-observability.yaml) включают OTLP-экспорт. Трассировка и создание span не требуют включения экспорта; для их просмотра в Jaeger нужен профиль и работающий приёмник.

## 3. Идентификаторы и их различия

| Идентификатор | Область действия | Где смотреть |
| --- | --- | --- |
| `requestId` | Один HTTP-запрос пользователя и вызванные им MCP-операции | MDC/логи, `X-Request-Id`, тело ошибки |
| `traceId` | Распределённая трасса с вложенными span | Логи, `X-Trace-Id`, тело ошибки, Jaeger |
| `spanId` | Один конкретный участок трассы | Логи и Jaeger |
| `errorId` | Один ответ с ошибкой | Логи, `X-Error-Id`, тело ошибки |
| `proposalId` | Связь между предложением статьи и отдельным запросом на её создание | `AskResponse`, заголовок подтверждения, логи и атрибуты span |

`requestId` и `traceId` не взаимозаменяемы: первый задаёт корреляцию на уровне нашего приложения, второй управляется системой трассировки. `errorId` позволяет найти именно обработанный сбой внутри запроса.

### Фильтр хоста

[RequestCorrelationFilter.doFilterInternal](../MCPHost/src/main/java/com/example/MCPHost/observability/RequestCorrelationFilter.java#L33) работает для `/api/wiki...`:

1. Принимает корректный `X-Request-Id` либо генерирует UUID.
2. Принимает необязательный `X-Proposal-Id` для корреляции подтверждения.
3. Помещает идентификаторы в MDC — контекст логирования текущего потока.
4. Добавляет идентификатор запроса в ответ; при наличии текущего span также добавляет `X-Trace-Id`.
5. Пишет события начала и завершения HTTP-запроса, статус и длительность.
6. Закрывает MDC scopes при выходе, в том числе при исключении.

Фильтр расположен после стандартного фильтра HTTP-наблюдений Spring Boot, чтобы использовать текущий HTTP span. Идентификаторы принимаются только в ограниченном формате: до 64 латинских букв, цифр, точек, подчёркиваний или дефисов.

На сервере [McpRequestCorrelationFilter](../MCPServer/src/main/java/com/example/MCPServer/observability/McpRequestCorrelationFilter.java) фиксирует входящие POST на `/mcp`. Долгоживущий GET-поток MCP не рассматривается как отдельный пользовательский вопрос.

### Ошибки

[GlobalExceptionHandler.handleExceptionInternal](../MCPHost/src/main/java/com/example/MCPHost/exception/GlobalExceptionHandler.java) дополняет Problem Details полями `errorId`, `requestId` и, при наличии активного span, `traceId`. `X-Error-Id` также возвращается заголовком.

Пример формы ответа, значения условные:

```json
{
  "status": 503,
  "detail": "MCP-сервер недоступен или соединение прервано. Не удалось выполнить чтение после разрешённых попыток.",
  "code": "MCP_UNAVAILABLE",
  "errorId": "идентификатор-ошибки",
  "requestId": "идентификатор-запроса",
  "traceId": "идентификатор-трассы"
}
```

Frontend показывает эти значения при ошибке. У успешного ответа их можно раскрыть в блоке «Диагностика запроса». Реализация — [index.html](../MCPHost/src/main/resources/static/index.html), функции `responseError` и обработчик отправки формы.

## 4. Журнал событий и общий механизм измерения

Общий механизм хоста находится в [WikiTelemetry.observe](../MCPHost/src/main/java/com/example/MCPHost/observability/WikiTelemetry.java#L22).

Вызов выглядит так:

```java
return telemetry.observe("wiki.agent.run", "ask", () -> run(question),
        result -> result.proposedArticle() == null ? "success" : "proposal");
```

Аргументы означают:

1. Имя наблюдения — какой участок измеряем.
2. Операцию — например, `ask`, `openrouter` или `search_articles`.
3. Действие — код, который необходимо выполнить.
4. Функцию определения результата — успех, ошибка инструмента или предложение черновика.

Внутри `observe()` создаётся Micrometer Observation. Пока его scope открыт, вложенные наблюдения становятся дочерними. В конце Observation останавливается, что позволяет зарегистрировать длительность и завершить span.

В `finally` фиксируется результат и длительность, поэтому событие завершения появляется и при исключении. При ошибке исходное исключение пробрасывается дальше. В трассу передаётся сокращённое описание с именем класса исключения, без исходного текста ответа внешнего сервиса.

Для измерения длительности используется `System.nanoTime()`, чтобы изменение системных часов не исказило интервал.

Структурированные события создаются через SLF4J `addKeyValue`. Например, логи могут содержать поля:

```json
{
  "event": "wiki.mcp.attempt.finished",
  "operation": "search_articles",
  "outcome": "success",
  "durationMs": 12,
  "requestId": "...",
  "traceId": "...",
  "spanId": "..."
}
```

Это иллюстрация полезных полей, а не сохранённый результат запуска; ECS добавляет время, уровень и другие поля.

Основные события:

| Событие | Где возникает |
| --- | --- |
| `http.request.started`, `http.request.finished` | Фильтр хоста |
| `wiki.agent.run.started/finished/failed` | Обработка вопроса |
| `agent.round.started`, `agent.model.response` | Очередной раунд и ответ модели |
| `wiki.model.complete.started/finished/failed` | Обращение к OpenRouter |
| `wiki.agent.tool.started/finished/failed` | Обработка запрошенного моделью инструмента |
| `wiki.mcp.call.started/finished/failed` | Логическая MCP-операция |
| `wiki.mcp.attempt.started/finished/failed` | Отдельная попытка MCP-вызова |
| `mcp.retry.started` | Начало повторной попытки чтения |
| `mcp.http.received` | Получение HTTP POST сервером |
| `server.tool.started/finished/failed` | Выполнение Java-кода инструмента на сервере |
| `article.proposed` | Модель подготовила валидный черновик |
| `article.confirmation_received` | Получен отдельный запрос создания с `proposalId` |
| `article.created/rejected/failed/outcome_unknown` | Итог команды создания со стороны хоста |
| `http.request.error` | Единый обработчик ошибок |

В обычный журнал не добавлены вопрос пользователя, ответ модели, API-ключ, аргументы инструмента или текст статьи. Имена неизвестных инструментов сводятся к `unknown` для метрик.

## 5. Метрики

### Что добавлено

Наблюдения хоста становятся таймерами через интеграцию Micrometer Observation с Actuator. Серверный инструмент измеряется явным `Timer`, поскольку контекст его выполнения восстанавливается отдельно.

| Метрика | Тип | Что измеряет |
| --- | --- | --- |
| `http.server.requests` | Timer | HTTP-запросы приложений, включая статусы и длительности |
| `http.client.requests` | Timer | HTTP-запросы через автоматически настроенный RestClient |
| `wiki.agent.run` | Timer | Полную обработку одного вопроса |
| `wiki.model.complete` | Timer | Одно обращение к OpenRouter, включая обработку ответа |
| `wiki.agent.tool` | Timer | Обработку одного вызова инструмента, предложенного моделью |
| `wiki.mcp.call` | Timer | Логическую MCP-операцию вместе с её попытками |
| `wiki.mcp.attempt` | Timer | Одну попытку, включая ожидание инициализации при повторе |
| `wiki.article.create` | Timer | Команду создания статьи через REST API хоста |
| `wiki.mcp.retries` | Counter | Число начатых повторных попыток чтения |
| `wiki.agent.limits` | Counter | Ошибки превышения лимита, дошедшие до HTTP-обработчика |
| `wiki.article.actions` | Counter | Этапы работы со статьёй на хосте |
| `wiki.server.tool` | Timer | Выполнение конкретного инструмента на MCPServer |
| `wiki.server.articles.created` | Counter | Успешные создания через инструменты сервера |

Timer содержит количество измерений, суммарную длительность и максимум. Гистограммы основных таймеров дают buckets для расчёта квантилей в системе мониторинга. Это не готовый дашборд.

### Метки и их количество

У пользовательских таймеров есть метки `operation` и `outcome`. Дополнительно Micrometer может добавлять свои стандартные метки. `application` отличает MCPHost от MCPServer.

Результаты включают `success`, `error`, `tool_error`, `proposal`, `awaiting_confirmation`. Успешный транспортный обмен может вернуть бизнес-ошибку инструмента: она учитывается как `tool_error`, даже если HTTP вернул `200`.

`requestId`, `proposalId`, тексты вопросов и ID статей не используются как метки метрик. У каждого запроса новый ID: такая метка создавала бы новые временные ряды вместо агрегирования. Идентификаторы добавляются только в логи и атрибуты span.

### Операция и попытка — разные измерения

[McpCallExecutor](../MCPHost/src/main/java/com/example/MCPHost/harness/McpCallExecutor.java#L31) создаёт внешний `wiki.mcp.call`, а каждую попытку оборачивает в `wiki.mcp.attempt`.

Если первая попытка чтения оборвалась, а вторая удалась, ожидается:

- один `wiki.mcp.call` с `outcome=success`;
- один неуспешный и один успешный `wiki.mcp.attempt`;
- увеличение `wiki.mcp.retries` на один.

Таким образом, можно увидеть нестабильность соединения, которая не привела к ошибке пользователя. Счётчик повторов увеличивается при начале реального повтора, а не при любом исключении.

### Как интерпретировать создание статьи

[WikiController.addArticle](../MCPHost/src/main/java/com/example/MCPHost/controller/WikiController.java#L64) различает ручной запрос и запрос с `proposalId`, затем учитывает результат записи.

Хост считает `created`, только когда получил успешный ответ сервера. MCPServer считает `wiki.server.articles.created`, когда его Java-код успешно создал статью. При потере ответа сервер мог уже увеличить свой счётчик, а хост зарегистрирует `outcome_unknown`. Это полезная диагностическая разница, а не повод автоматически повторять запись.

Событие `confirmation_received` означает получение запроса с корреляционным заголовком. Оно не доказывает личность пользователя или факт изучения текста. `proposalId` не является токеном авторизации.

Нажатие «Отменить» остаётся локальным действием браузера: отдельной серверной метрики отмены сейчас нет. Запрос, отклонённый Bean Validation до входа в метод контроллера, виден в HTTP-метриках, но не в `wiki.article.create`.

### Где смотреть метрики

После обычного запуска:

- Хост: `http://localhost:8081/actuator/metrics`.
- Сервер: `http://localhost:8080/actuator/metrics`.
- Prometheus-формат: `/actuator/prometheus` на обоих приложениях.
- Состояние приложения: `/actuator/health`.

Примеры URL:

```text
http://localhost:8081/actuator/metrics/wiki.agent.run
http://localhost:8081/actuator/metrics/wiki.model.complete
http://localhost:8081/actuator/metrics/wiki.mcp.attempt?tag=operation:search_articles
http://localhost:8081/actuator/metrics/wiki.article.actions?tag=action:created
http://localhost:8080/actuator/metrics/wiki.server.tool
```

Метрика появляется после первого использования соответствующего участка. Например, отсутствие `wiki.mcp.retries` до первого повтора нормально. Эндпоинт `health` сам по себе не подтверждает доступность выбранной модели OpenRouter.

Метрики хранятся в памяти процесса и сбрасываются после перезапуска. В этой итерации добавлены endpoints для сбора, но сервер Prometheus и хранилище истории метрик не запускаются и не поставляются в Compose. Его можно подключить к двум `/actuator/prometheus` отдельно.

## 6. Трассировка OpenRouter и MCP

### OpenRouter

[OpenRouterService.complete](../MCPHost/src/main/java/com/example/MCPHost/service/OpenRouterService.java#L29) создаёт `wiki.model.complete`. Внутри выполняется реальный HTTP-запрос.

[OpenRouterConfig](../MCPHost/src/main/java/com/example/MCPHost/config/OpenRouterConfig.java#L11) теперь использует внедрённый `RestClient.Builder`. Раньше использовался самостоятельный `RestClient.builder()`, который не получает автоматически настройки наблюдаемости Boot. Внедрённый builder позволяет получить HTTP-наблюдения и передачу контекста трассировки.

Время `wiki.model.complete` включает сеть, ожидание API и преобразование ответа. Его нельзя считать чистым временем вычислений модели. Внутреннюю трассу OpenRouter мы не получаем.

### Почему MCP потребовал отдельной настройки

MCP SDK использует собственный JDK HTTP transport и реактивные участки. Нельзя рассчитывать, что MDC и текущий span servlet-потока автоматически окажутся в его сетевом callback или в потоке выполнения инструмента сервера.

Решение состоит из двух путей переноса одного контекста:

1. **HTTP-заголовки** — для корреляции HTTP-запроса на сервере.
2. **MCP `_meta`** — для восстановления контекста непосредственно при выполнении инструмента.

[McpTraceContext](../MCPHost/src/main/java/com/example/MCPHost/observability/McpTraceContext.java#L19) снимает текущий trace context через `Propagator` и добавляет `X-Request-Id`/`X-Proposal-Id` из MDC. Это не параметры бизнес-инструмента и не данные, которые выбирает модель.

[McpObservabilityConfig](../MCPHost/src/main/java/com/example/MCPHost/config/McpObservabilityConfig.java#L17) регистрирует два customizer:

- `McpClient.SyncSpec`: захватывает заголовки в `McpTransportContext` на стороне вызывающего потока;
- `HttpClientStreamableHttpTransport.Builder`: переносит уже захваченные значения в HTTP-запрос.

Снятие контекста делается до смены потока. Customizer транспорта не пытается прочитать MDC чужого сетевого потока.

[WikiMcpService.callTool](../MCPHost/src/main/java/com/example/MCPHost/service/WikiMcpService.java#L102) также передаёт `traceContext.metadata()` в третий аргумент `CallToolRequest`. Эти данные сериализуются в `_meta`, отдельно от `arguments`. Список инструментов тоже запрашивается с metadata.

### Серверный участок

Методы [ArticleTools](../MCPServer/src/main/java/com/example/MCPServer/tools/ArticleTools.java) получили служебный параметр `McpSyncRequestContext`. Его внедряет Spring AI; он не становится аргументом JSON Schema инструмента.

[ServerToolTelemetry.observe](../MCPServer/src/main/java/com/example/MCPServer/observability/ServerToolTelemetry.java#L27):

1. Читает `_meta` через `requestMeta()`.
2. Извлекает родительский trace context через `Propagator`.
3. Создаёт SERVER span `wiki.server.tool`.
4. Восстанавливает MDC request/proposal IDs на время выполнения.
5. Измеряет Java-операцию таймером.
6. Записывает результат и закрывает span/scopes при любом исходе.

Если клиент не передал наш metadata, сервер всё равно измерит вызов, но связь с трассой этого клиента не гарантируется. Если передан только trace context без requestId, сервер создаст собственный requestId.

### Ожидаемая структура

```text
HTTP POST /api/wiki/ask                         MCPHost
└── wiki.agent.run
    ├── wiki.mcp.call [list_tools]
    │   └── wiki.mcp.attempt
    ├── wiki.model.complete
    │   └── HTTP POST /chat/completions
    ├── wiki.agent.tool [search_articles]
    │   └── wiki.mcp.call
    │       └── wiki.mcp.attempt
    │           ├── HTTP POST /mcp              MCPServer
    │           └── wiki.server.tool           MCPServer
    └── wiki.model.complete
        └── HTTP POST /chat/completions
```

Это пример одного возможного ответа модели. Модель может выбрать другую последовательность, а библиотеки могут добавить свои span. `wiki.server.tool` восстанавливает родителя из `_meta`, поэтому серверный HTTP span и span инструмента могут быть соседними дочерними span одной попытки, а не строго вложенными друг в друга. У `tools/list` нет нашего `wiki.server.tool`, поскольку этот запрос выполняется SDK, а не методом ArticleTools.

## 7. Корреляция подтверждения статьи

[WikiAgentService](../MCPHost/src/main/java/com/example/MCPHost/service/WikiAgentService.java) генерирует UUID `proposalId` при выдаче валидного черновика. Значение возвращается отдельным полем [AskResponse](../MCPHost/src/main/java/com/example/MCPHost/dto/wiki/AskResponse.java), а событие `article.proposed` фиксируется в контексте этого идентификатора.

[Frontend](../MCPHost/src/main/resources/static/index.html) передаёт `proposalId` в обработчик карточки. Нажатие «Создать статью» отправляет:

```http
POST /api/wiki/articles
Content-Type: application/json
X-Proposal-Id: UUID-черновика
```

Тело по-прежнему содержит только `id`, `title`, `content`. Модель не должна знать о служебном идентификаторе.

Подтверждение — новый HTTP-запрос с новым `requestId` и собственной трассой. На корневой span и дочерние наблюдения добавляется атрибут `proposal.id`. По одному `proposalId` можно сопоставить:

```text
trace A → article.proposed
trace B → article.confirmation_received → article.created
```

Мы не держим исходную трассу открытой, пока человек читает черновик, и не выдаём два независимых HTTP-запроса за один непрерывный запуск агента. Связь реализована атрибутом и логами; отдельный OpenTelemetry Span Link не создаётся. Серверного хранилища ожидающих подтверждения действий по-прежнему нет.

## 8. Запуск и ручная проверка

### Обычный запуск без Docker

Запустите сервер и хост привычным способом. Метрики и JSON-логи уже доступны. OTLP-экспорт выключен, поэтому внешняя инфраструктура не нужна.

### Просмотр трасс в Jaeger

Из корня репозитория:

```powershell
docker compose -f compose.observability.yaml up -d
```

[compose.observability.yaml](../compose.observability.yaml) поднимает только Jaeger: UI на `http://localhost:16686`, OTLP HTTP на порту `4318`. Образ закреплён на версии `2.23.0`. Хранилище трасс в этой конфигурации временное, постоянный том не настроен.

В терминале сервера:

```powershell
cd MCPServer
.\gradlew.bat bootRun --args="--spring.profiles.active=observability"
```

В другом терминале, начиная из корня:

```powershell
cd MCPHost
.\gradlew.bat bootRun --args="--spring.profiles.active=observability"
```

При запуске из IDE укажите active profile `observability` у обоих приложений. Рабочие каталоги остаются MCPServer и MCPHost соответственно. После изменения frontend обновите страницу через Ctrl+F5.

Затем:

1. Задайте вопрос о документации.
2. Раскройте «Диагностика запроса», скопируйте traceId.
3. Откройте Jaeger и найдите трассу по ID. Экспорт асинхронный: появление может занять несколько секунд.
4. Сравните время `wiki.model.complete` и `wiki.mcp.call`.
5. Откройте Actuator metrics и сравните количество обращений к модели с числом запросов пользователя.

Чтобы остановить Jaeger:

```powershell
docker compose -f compose.observability.yaml down
```

### Сценарии для проверки

| Сценарий | Что ожидается |
| --- | --- |
| Обычный вопрос | Один `wiki.agent.run`, несколько дочерних операций, результат `success` |
| Ошибка OpenRouter | Неуспешный `wiki.model.complete`, ошибка с request/trace/error IDs |
| Неуспешная попытка MCP с последующим успехом | Один успешный call, две attempts, один retry |
| MCP недоступен во всех попытках | `503`, неуспешные MCP-наблюдения, запись общей ошибки |
| Модель превысила лимит | Увеличение `wiki.agent.limits` с соответствующим `type` |
| Предложена статья | `outcome=proposal` у run, событие `article.proposed`, файл ещё не создаётся |
| Подтверждена новая статья | Новая трасса, тот же proposalId, события confirmation/created и серверный счётчик |
| Повторное создание ID | `409`, MCP `tool_error`, статья не создаётся повторно |

Поведение модели недетерминировано: нельзя гарантировать, что конкретный вопрос всегда создаст одинаковое число вызовов. Превышение лимита надёжнее проверять временным уменьшением настройки и затем возвращать её обратно.

## 9. Границы реализации

- История диалога не добавлена. Наблюдаемость не даёт модели память предыдущих вопросов.
- Метрики токенов, денежный бюджет и цена вызова ещё не учитываются: текущий DTO ответа OpenRouter не обрабатывает usage.
- Журнал выводится в консоль; центральное хранилище логов и долговечный аудит не подключены.
- Поставляется Jaeger для просмотра трасс. Prometheus-сервер, Grafana и готовые дашборды не добавлены.
- Метрики сбрасываются после перезапуска приложения, Jaeger использует временное хранилище.
- `proposalId` служит корреляции и не заменяет авторизацию, проверку прав или сохранённое серверное подтверждение.
- Наблюдаемость не добавляет повторов записи, не меняет лимиты и не устраняет причину прежних 502 автоматически.
- JSON-логи включены для всего приложения. Наши события имеют дополнительные поля `event`, `operation`, `outcome`; формат логов библиотек определяется их собственными сообщениями.
- Sampling `1.0` выбран для локального изучения. Метрики агрегируются независимо от того, отправлена ли конкретная трасса в Jaeger.

## 10. Источники и выполненная проверка

При реализации использованы текущие API установленных MCP SDK и Spring AI, а также официальные справочники:

- [Spring Boot Observability](https://docs.spring.io/spring-boot/reference/actuator/observability.html): ObservationRegistry, метки и сигналы.
- [Spring Boot Metrics](https://docs.spring.io/spring-boot/reference/actuator/metrics.html): Actuator и интеграция метрик.
- [Spring Boot Tracing](https://docs.spring.io/spring-boot/reference/actuator/tracing.html): OpenTelemetry starter, OTLP и RestClient.Builder.
- [Spring AI: специальные MCP-параметры](https://docs.spring.io/spring-ai/reference/mcp/annotations/special-params.html): McpSyncRequestContext и requestMeta.
- [Jaeger 2.23](https://www.jaegertracing.io/docs/2.23/deployment/): локальный приём OTLP и UI.

Проверены diff, места создания изменённых DTO, сигнатуры customizer/SDK и API Micrometer Tracing по установленным библиотекам. Сборка, тесты, запросы к OpenRouter и запуск Docker не выполнялись по принятому в проекте разделению работы. Следующая проверка — запуск обоих приложений пользователем и сценарии из раздела 8.
