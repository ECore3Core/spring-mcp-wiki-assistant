# Spring MCP Wiki Assistant

Учебный проект: помощник по корпоративной Wiki на Java. Пользователь задаёт вопрос в чате, модель выбирает инструменты для поиска и чтения статей, а хост выполняет вызовы через MCP и возвращает ответ со ссылками на документацию.

В одном репозитории находятся два независимых Spring Boot приложения:

| Приложение | Адрес | Назначение |
| --- | --- | --- |
| `MCPHost` | `http://localhost:8081` | Web-интерфейс, REST API, MCP-клиент и цикл работы с моделью через OpenRouter |
| `MCPServer` | `http://localhost:8080/mcp` | MCP-сервер с инструментами и файловым хранилищем статей |

Оба приложения по умолчанию слушают только `127.0.0.1`.

## Что умеет

- Отвечает на вопросы по документации с использованием инструментов Wiki.
- Показывает Markdown: заголовки, списки, таблицы и блоки кода.
- Предоставляет скачивание статьи в формате `.md`.
- Позволяет создавать статьи через REST API или по явной просьбе пользователя в чате.
- Содержит 27 демонстрационных статей: деплой, интеграции, API, DWH, ETL, эксплуатация и другие темы IT-компании.
- Позволяет вызывать инструменты через REST API хоста без обращения к модели.

Документация описывает вымышленную компанию и предназначена для изучения интеграций.

## Архитектура

```mermaid
sequenceDiagram
    actor User as Пользователь
    participant UI as Браузер
    participant Controller as WikiController
    participant Agent as WikiAgentService
    participant Router as OpenRouterService / OpenRouter
    participant Model as Модель
    participant MCP as WikiMcpService / MCP-клиент
    participant Server as ArticleTools / ArticleService

    User->>UI: Вопрос по документации
    UI->>Controller: POST /api/wiki/ask
    Controller->>Agent: ask(question)
    Agent->>MCP: listTools()
    MCP->>Server: tools/list через MCP
    Server-->>Agent: Имена, описания и схемы аргументов
    Agent->>Router: Вопрос + определения инструментов
    Router->>Model: Запрос к модели
    Model-->>Agent: tool_calls через OpenRouter
    Agent->>MCP: invoke(name, arguments)
    MCP->>Server: tools/call через MCP
    Server-->>Agent: Результат выполнения Java-кода
    Agent->>Router: История + результат инструмента
    Router->>Model: Продолжение генерации
    Model-->>UI: Итоговый ответ через хост
```

Модель возвращает имя инструмента и аргументы в `tool_calls`. `WikiAgentService` проверяет имя и JSON аргументов, затем передаёт вызов MCP-клиенту. Логику поиска, чтения и записи выполняет Java-код сервера. Модель не подключается к MCP-серверу самостоятельно.

Взаимодействие хоста с MCP-сервером использует JSON-RPC и транспорт Streamable HTTP. Обращение к модели — отдельный HTTP-запрос через OpenRouter. Если требуется несколько инструментов, цикл повторяется; сейчас установлен предел в пять обращений к модели на один вопрос.

## Стек

Версии из файлов сборки проекта:

- Java 25;
- Spring Boot 4.2.1, Spring MVC;
- Spring AI 2.1.1 для MCP-клиента и сервера;
- Spring RestClient для OpenRouter;
- springdoc OpenAPI 3.2.1 / Swagger UI;
- Gradle Wrapper, Kotlin DSL, Lombok;
- HTML, CSS и JavaScript без отдельной сборки frontend.

## Быстрый старт

Потребуются JDK 25, доступ в интернет для загрузки зависимостей и API-ключ OpenRouter для чата. Gradle отдельно устанавливать не нужно: wrapper включён в каждый проект.

### 1. Настроить OpenRouter

Из корня репозитория в PowerShell:

```powershell
Copy-Item MCPHost/.env.example MCPHost/.env
```

Заполните `MCPHost/.env` локальными значениями:

```dotenv
OPENROUTER_API_KEY=<ваш API-ключ>
OPENROUTER_MODEL=<идентификатор модели с поддержкой tool calling>
```

`OPENROUTER_MODEL` переопределяет модель из `MCPHost/src/main/resources/application.yaml`. Выбирайте доступную вашему аккаунту модель с поддержкой инструментов; стоимость и доступность зависят от OpenRouter и провайдера модели.

Файл `.env` загружается Spring из **текущего рабочего каталога хоста**. При запуске из IDE укажите working directory `MCPHost`. Это файл свойств, поэтому значения записываются без окружающих кавычек. `.env` исключён из Git; в репозиторий входит только пустой шаблон `.env.example`.

### 2. Запустить MCP-сервер

В первом терминале:

```powershell
cd MCPServer
.\gradlew.bat bootRun
```

Дождитесь успешного запуска на порту `8080`.

### 3. Запустить хост

Во втором терминале, начиная из корня репозитория:

```powershell
cd MCPHost
.\gradlew.bat bootRun
```

Хост подключается к MCP-серверу при старте, поэтому порядок запуска важен. В Linux/macOS вместо `.\gradlew.bat` используйте `./gradlew`.

### 4. Открыть интерфейс

- Чат: [http://localhost:8081/](http://localhost:8081/)
- Swagger UI хоста: [http://localhost:8081/swagger-ui/index.html](http://localhost:8081/swagger-ui/index.html)

Пример вопроса: «Найди документацию по DWH и объясни, как сверить витрину заказов с Orders API». Названия статей в ответе должны вести на скачивание Markdown-файлов.

Для проверки MCP без модели используйте `/api/wiki/tools` и `/api/wiki/articles`. Эти запросы не обращаются к OpenRouter. MCP endpoint `/mcp` предназначен для MCP-клиента; список инструментов удобно смотреть через REST API хоста.

## REST API хоста

Базовый адрес: `http://localhost:8081`.

| Метод | Путь | Назначение |
| --- | --- | --- |
| `POST` | `/api/wiki/ask` | Задать вопрос агенту с использованием модели |
| `GET` | `/api/wiki/tools` | Получить имена, описания и JSON Schema инструментов |
| `GET` | `/api/wiki/articles` | Получить список статей |
| `GET` | `/api/wiki/articles/search?query=DWH` | Найти статьи без обращения к модели |
| `GET` | `/api/wiki/articles/{id}` | Прочитать статью |
| `GET` | `/api/wiki/articles/{id}/download` | Скачать статью как `.md` |
| `POST` | `/api/wiki/articles` | Создать статью без обращения к модели |

Тело запроса `POST /api/wiki/ask`:

```json
{
  "question": "Какие слои есть в DWH? Дай ссылки на документацию."
}
```

Ответ содержит `question` и `answer`. В `answer` возвращается текст в формате Markdown.

Тело запроса `POST /api/wiki/articles`:

```json
{
  "id": "integration-checklist",
  "title": "Чек-лист интеграции",
  "content": "Перед интеграцией согласуйте контракт API, таймауты и обработку ошибок."
}
```

При успешном создании REST API возвращает `201`, при повторном ID — `409`, при некорректных данных — `400`. В ответах прямых вызовов инструментов используется `ToolResult` с полями `error` и `content`; проверяйте их вместе с HTTP-статусом. Пустой результат поиска — нормальный ответ без найденных статей.

## MCP-инструменты и статьи

| Инструмент | Аргументы | Результат |
| --- | --- | --- |
| `list_articles` | Нет | Список ID и названий |
| `get_article` | `id` | Полная статья |
| `search_articles` | `query` | Список подходящих ID и названий |
| `add_article` | `id`, `title`, `content` | Созданная статья |

Поиск работает по подстроке в названии и содержимом без учёта регистра. Исправление опечаток, полнотекстовый индекс и векторный поиск пока отсутствуют.

Встроенные статьи лежат в `MCPServer/src/main/resources/wiki`. Формат файла — UTF-8 Markdown; имя задаёт ID, первая строка содержит заголовок:

```markdown
# Название статьи

Содержимое статьи.
```

Новые статьи сохраняются в `./wiki-data` относительно рабочего каталога сервера. При запуске по инструкции это `MCPServer/wiki-data`. Путь задаётся свойством `wiki.articles.directory` и бином `WikiArticleProperties`.

При старте сервер загружает встроенные и добавленные статьи в память. Внешние изменения файлов подхватываются после перезапуска. ID должны быть уникальными среди обоих источников и состоять из строчных латинских букв, цифр и разделяющих дефисов, например `integration-checklist`. Новые статьи сохраняются между перезапусками; изменение и удаление через инструменты пока не реализованы.

## Структура кода

```text
MCPHost/
  src/main/java/com/example/MCPHost/
    config/          # ConfigurationProperties и конфигурация клиентов
    controller/      # WikiController: REST API
    dto/             # Модели Wiki, MCP и OpenRouter
    service/         # WikiAgentService, WikiMcpService, OpenRouterService
  src/main/resources/
    application.yaml
    static/          # index.html и Markdown renderer
MCPServer/
  src/main/java/com/example/MCPServer/
    config/          # WikiArticleProperties
    dto/wiki/        # Article и ArticleSummary
    service/         # ArticleService: загрузка, поиск, запись
    tools/           # ArticleTools: публикация MCP-инструментов
  src/main/resources/
    application.yaml
    wiki/            # 27 встроенных статей
```

## Текущее состояние и дальнейшее развитие

Это учебный прототип. Каждый вопрос обрабатывается отдельно: история чата между HTTP-запросами не передаётся модели. Ответ приходит целиком, без потоковой генерации. Для создания статьи агент ориентируется на системную инструкцию и явную просьбу пользователя; отдельного механизма подтверждения записи пока нет.

Дальнейшие направления развития harness на стороне хоста:

- управляемые лимиты вызовов инструментов, времени выполнения и бюджета;
- подтверждение операций записи и политики доступа к инструментам;
- наблюдаемость: метрики, трассировка и журнал вызовов;
- сохранение истории диалога и управление контекстом;
- обработка сбоев модели и MCP-сервера;
- сценарии оценки качества ответов и выбора инструментов.

OpenRouter отвечает за доступ к модели. Цикл агента, выполнение инструментов и перечисленные ограничения контролирует приложение-хост.
