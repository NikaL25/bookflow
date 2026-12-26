# BookFlow — Руководство по тестированию API в Swagger UI

Практический справочник с готовыми тестовыми данными для быстрой проверки **всех 39 эндпоинтов** платформы **BookFlow** (Auth Service + Library Service через API Gateway).

> **Примечание о безопасности:** реальные пароли и ключи не хранятся в этом документе. Для тестов от роли `USER` можно за 5 секунд зарегистрировать новый аккаунт через `POST /api/auth/register`. Для тестов от роли `ADMIN` используйте учётные данные администратора из вашего локального `.env` (`admin@bookflow.local`).

---

## 1. Быстрый старт в Swagger UI

| Ссылка | Назначение |
| --- | --- |
| **https://bookflow-nika-gateway.onrender.com/swagger-ui.html** | Единый Swagger UI через API Gateway (Production / Render) |
| **https://bookflow-nika-gateway.onrender.com/swagger-ui/index.html?urls.primaryName=Auth%20Service%20API** | Прямая ссылка на раздел **Auth Service API** (13 ручек) |
| **https://bookflow-nika-gateway.onrender.com/swagger-ui/index.html?urls.primaryName=Library%20Service%20API** | Прямая ссылка на раздел **Library Service API** (26 ручек) |
| `http://localhost:8080/swagger-ui.html` | Локальный Docker Compose Swagger UI |

> **Холодный старт Render Free:** если сервисы не использовались более 15 минут, первый запрос может выполняться 30–60 секунд, пока контейнеры просыпаются. Все последующие запросы работают мгновенно.

### Как переключать сервисы и авторизовываться

1. В самой верхней зелёной панели Swagger UI справа выберите нужный сервис в списке **`Select a definition`**:
   - **`Auth Service API`** — регистрация, вход, обновление токена, профиль, управление пользователями.
   - **`Library Service API`** — книги, авторы, категории, физические копии, бронирования (FIFO), займы и статистика.
2. Перейдите в **`Auth Service API` → `POST /api/auth/login`** → нажмите **Try it out** → введите email и пароль → **Execute**.
3. Из ответа скопируйте значение поля **`accessToken`** (без кавычек).
4. Нажмите кнопку **Authorize** (замок в правом верхнем углу), вставьте скопированный `accessToken` в поле `Value` → **Authorize** → **Close**.
5. При переключении на **`Library Service API`** снова нажмите **Authorize** и вставьте тот же `accessToken`.

---

## 2. Готовые публичные ID в живой базе Neon

Эти записи уже существуют в каталоге — их можно сразу подставлять в `GET`, `POST /api/reservations`, `GET /api/books/{bookId}/queue` и т.д.:

| Сущность | Название | UUID |
| --- | --- | --- |
| **Book** | *Clean Code* (`ISBN: 978-0132350884`, 2 копии) | `0970e781-37d5-47f1-bd7e-4454c90d0e4b` |
| **Book** | *Designing Data-Intensive Applications* (`ISBN: 978-1449373320`, 1 копия) | `52a0126f-2788-41ea-9837-8e1ccf5d056d` |
| **Author** | Robert Martin | `668185b4-149a-4380-8c83-a1ea1e3a9455` |
| **Author** | Martin Kleppmann | `56e9db5a-5e67-4f9c-b381-d72d32066d56` |
| **Category** | Software Engineering | `fa791007-889a-428b-8074-0536b36a8618` |
| **Category** | Distributed Systems | `7e21690d-fccf-401b-b98a-9200f38075f7` |

---

## 3. Быстрый сквозной сценарий проверки (5 минут)

Рекомендуемый порядок, чтобы протестировать весь жизненный цикл библиотеки без ошибок:

1. **`Auth Service API` → `POST /api/auth/register`** — создайте тестового читателя, скопируйте его `id` (`<USER_ID>`).
2. **`Auth Service API` → `POST /api/auth/login`** — войдите под этим читателем, скопируйте `accessToken` и авторизуйтесь через **Authorize**.
3. **`Auth Service API` → `GET /api/users/me`** — убедитесь, что профиль возвращается по JWT.
4. **`Library Service API` → `GET /api/books`** — просмотрите каталог.
5. **`Library Service API` → `POST /api/reservations`** — забронируйте *Clean Code* (`0970e781-37d5-47f1-bd7e-4454c90d0e4b`), скопируйте `id` (`<RESERVATION_ID>`) и проверьте статус `READY_FOR_PICKUP`.
6. **`Auth Service API` → `POST /api/auth/login`** — войдите под **`ADMIN`** (`admin@bookflow.local`) и обновите `accessToken` в **Authorize**.
7. **`Library Service API` → `POST /api/admin/loans/issue`** — выдайте забронированную книгу по `userId` + `reservationId`, скопируйте `id` (`<LOAN_ID>`).
8. **`Library Service API` → `POST /api/loans/{id}/renew`** — войдите обратно под читателем (или продлите займ) и проверьте, что `dueDate` сдвинулся на `+7 дней`.
9. **`Library Service API` → `POST /api/admin/loans/{id}/return`** (под `ADMIN`) — оформите возврат книги, статус займа станет `RETURNED`, а физическая копия снова станет `AVAILABLE`.
10. **`Library Service API` → `GET /api/admin/loans/statistics`** (под `ADMIN`) — проверьте обновлённую статистику библиотеки.

---

## 4. Auth Service API (раздел `Select a definition → Auth Service API`)

### 4.1. Аутентификация (`AuthenticationController`)

#### `POST /api/auth/register` — Регистрация нового читателя
- **Доступ:** `Public` (без токена). Всегда автоматически назначает роль `USER` (публичная регистрация `ADMIN` запрещена).
- **Правила валидации:** пароль 8–128 символов, минимум 1 заглавная буква, 1 строчная буква и 1 цифра.
- **Куда вводить:** Request Body (`application/json`).
```json
{
  "firstName": "Alex",
  "lastName": "Petrov",
  "email": "alex.tester@bookflow.dev",
  "password": "StrongPassword123",
  "phoneNumber": "+995 555 123 456"
}
```
- **Ожидаемый ответ:** `201 Created`, безопасный `UserResponse` (без `passwordHash`). Сохраните `id` как `<USER_ID>`.

---

#### `POST /api/auth/login` — Вход и получение RS256 JWT
- **Доступ:** `Public`. Устанавливает `HttpOnly` cookie `bookflow_refresh_token` и CSRF-заголовок `X-XSRF-TOKEN`.
- **Куда вводить:** Request Body (`application/json`).
```json
{
  "email": "alex.tester@bookflow.dev",
  "password": "StrongPassword123"
}
```
*(Для входа как `ADMIN` укажите `"email": "admin@bookflow.local"` и пароль администратора из `.env`.)*
- **Ожидаемый ответ:** `200 OK` с полями `accessToken`, `tokenType: "Bearer"`, `expiresInSeconds: 900`, `user`. Скопируйте `accessToken` в кнопку **Authorize**.

---

#### `GET /api/auth/csrf` — Получение CSRF-токена
- **Доступ:** `Public`.
- **Что делает:** выпускает cookie `XSRF-TOKEN` и возвращает тот же токен в JSON (`csrfToken`) и заголовке `X-XSRF-TOKEN` (используется фронтендом перед `/refresh` и `/logout`).
- **Куда вводить:** параметров нет → **Execute**.
- **Ожидаемый ответ:** `200 OK`, `{ "csrfToken": "..." }`.

---

#### `POST /api/auth/refresh` — Ротация Refresh Token и новый Access Token
- **Доступ:** `Public` (требует `HttpOnly` cookie `bookflow_refresh_token` после `/login` + совпадение cookie `XSRF-TOKEN` и заголовка `X-XSRF-TOKEN`).
- **Как проверить:** после `POST /api/auth/login` скопируйте значение `x-xsrf-token` из **Response headers** (или из `GET /api/auth/csrf`) и передайте его в заголовок `X-XSRF-TOKEN` (удобнее проверять в браузере/Postman/curl с cookies).
- **Ожидаемый ответ:** `200 OK`, новый `accessToken` + ротация refresh cookie (повторное использование старого refresh-токена отзывает всю сессию и возвращает `401`).

---

#### `POST /api/auth/logout` — Выход из системы
- **Доступ:** `Public` (требует cookie `XSRF-TOKEN` и заголовок `X-XSRF-TOKEN`).
- **Что делает:** отзывает текущий refresh-токен в базе `auth_db` и очищает cookies.
- **Ожидаемый ответ:** `204 No Content`.

---

### 4.2. Профиль текущего пользователя (`UserController`)

#### `GET /api/users/me` — Получить свой профиль
- **Доступ:** `USER` / `ADMIN` (JWT в **Authorize**).
- **Что делает:** извлекает UUID строго из подписанного JWT (`sub`), игнорируя любые поддельные заголовки.
- **Куда вводить:** параметров нет → **Execute**.
- **Ожидаемый ответ:** `200 OK` с данными текущего пользователя.

---

#### `PUT /api/users/me` — Полное обновление своего профиля
- **Доступ:** `USER` / `ADMIN`. Не позволяет менять роли, статус аккаунта или пароль.
- **Куда вводить:** Request Body (`application/json`).
```json
{
  "firstName": "Alexander",
  "lastName": "Petrov",
  "phoneNumber": "+995 599 000 111"
}
```
- **Ожидаемый ответ:** `200 OK`, обновлённый `UserResponse`.

---

#### `PATCH /api/users/me` — Частичное обновление своего профиля
- **Доступ:** `USER` / `ADMIN`.
- **Куда вводить:** Request Body (`application/json`) — можно передать только нужные поля.
```json
{
  "phoneNumber": "+995 577 222 333"
}
```
- **Ожидаемый ответ:** `200 OK`.

---

#### `POST /api/users/me/password` — Смена пароля
- **Доступ:** `USER` / `ADMIN`. Проверяет текущий пароль и отзывает активные refresh-токены.
- **Куда вводить:** Request Body (`application/json`).
```json
{
  "currentPassword": "StrongPassword123",
  "newPassword": "NewStrongPassword456"
}
```
- **Ожидаемый ответ:** `204 No Content`. *(Чтобы вернуть пароль обратно, поменяйте поля местами.)*

---

### 4.3. Администрирование пользователей (`ADMIN`)

> Для всех ручек ниже авторизуйтесь токеном **`ADMIN`** (`admin@bookflow.local`).

#### `GET /api/users` — Список и поиск пользователей с пагинацией
- **Доступ:** `ADMIN`.
- **Query-параметры (все опциональные):**
  - `search`: `alex` (поиск по имени, фамилии или email)
  - `enabled`: `true`
  - `page`: `0`
  - `size`: `10`
  - `sortBy`: `createdAt`
  - `sortDir`: `desc`
- **Ожидаемый ответ:** `200 OK`, `PageResponse<UserResponse>`.

---

#### `GET /api/users/{id}` — Детали пользователя по UUID
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<USER_ID>` (UUID пользователя из `GET /api/users`).
- **Ожидаемый ответ:** `200 OK`.

---

#### `GET /api/users/stats` — Статистика пользователей
- **Доступ:** `ADMIN`.
- **Куда вводить:** параметров нет → **Execute**.
- **Ожидаемый ответ:** `200 OK` (`totalUsers`, `enabledUsers`, `adminUsers`).

---

#### `PATCH /api/users/{id}/status` — Блокировка / разблокировка пользователя
- **Доступ:** `ADMIN`. Запрещает деактивировать последнего активного администратора.
- **Path-параметр `id`:** `<USER_ID>` тестового читателя (не отключайте `admin@bookflow.local`).
- **Request Body:**
```json
{
  "enabled": false
}
```
- **Ожидаемый ответ:** `200 OK` (`enabled: false`; вход заблокированного пользователя вернёт `403`). Чтобы разблокировать обратно, отправьте `{ "enabled": true }`.

---

#### `PATCH /api/users/{id}/role` — Изменение ролей пользователя
- **Доступ:** `ADMIN`. Запрещает снимать роль `ADMIN` у последнего активного администратора.
- **Path-параметр `id`:** `<USER_ID>` тестового пользователя.
- **Request Body** (допустимые значения: `"USER"`, `"ADMIN"`):
```json
{
  "roles": ["USER", "ADMIN"]
}
```
- **Ожидаемый ответ:** `200 OK`. Чтобы вернуть обычную роль, отправьте `{ "roles": ["USER"] }`.

---

#### `GET /api/internal/users/{id}/status` — Внутренняя проверка статуса (служебная)
- **Назначение:** вызывается напрямую `library-service` для проверки активности аккаунта перед бронированием. **Через публичный API Gateway этот путь не проксируется** (защита внутренней границы сервисов).

---

## 5. Library Service API (раздел `Select a definition → Library Service API`)

### 5.1. Авторы (`Authors`)

#### `GET /api/authors` — Список и поиск авторов
- **Доступ:** `Public` (токен не обязателен).
- **Query-параметры (опционально):** `search = Martin`, `page = 0`, `size = 10`, `sort = lastName,asc`.
- **Ожидаемый ответ:** `200 OK`, страница авторов.

#### `GET /api/authors/{id}` — Автор по ID
- **Доступ:** `Public`.
- **Path-параметр `id`:** `668185b4-149a-4380-8c83-a1ea1e3a9455` (*Robert Martin*).
- **Ожидаемый ответ:** `200 OK`.

#### `POST /api/authors` — Создать автора
- **Доступ:** `ADMIN`.
- **Правило валидации:** `birthDate` должна быть датой в прошлом (`YYYY-MM-DD`).
- **Request Body:**
```json
{
  "firstName": "Joshua",
  "lastName": "Bloch",
  "biography": "Software engineer, author of Effective Java and lead architect of Java Collections.",
  "birthDate": "1961-08-28"
}
```
- **Ожидаемый ответ:** `201 Created`. Сохраните `id` как `<NEW_AUTHOR_ID>`.

#### `PUT /api/authors/{id}` — Полная замена данных автора
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<NEW_AUTHOR_ID>`.
- **Request Body:**
```json
{
  "firstName": "Joshua",
  "lastName": "Bloch",
  "biography": "Author of Effective Java (3rd Edition) and Java Concurrency in Practice co-author.",
  "birthDate": "1961-08-28"
}
```
- **Ожидаемый ответ:** `200 OK`.

#### `PATCH /api/authors/{id}` — Частичное обновление автора
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<NEW_AUTHOR_ID>`.
- **Request Body:**
```json
{
  "biography": "Renowned Java platform designer and author of Effective Java."
}
```
- **Ожидаемый ответ:** `200 OK`.

#### `DELETE /api/authors/{id}` — Удалить автора
- **Доступ:** `ADMIN`. Запрещено удалять автора, к которому привязаны книги (`409 Conflict`).
- **Path-параметр `id`:** `<NEW_AUTHOR_ID>` (после удаления тестовой книги, либо создайте отдельного автора для проверки удаления).
- **Ожидаемый ответ:** `204 No Content`.

---

### 5.2. Категории (`Categories`)

#### `GET /api/categories` — Список и поиск категорий
- **Доступ:** `Public`.
- **Query-параметры (опционально):** `search = Software`, `page = 0`, `size = 10`.
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/categories/{id}` — Категория по ID
- **Доступ:** `Public`.
- **Path-параметр `id`:** `fa791007-889a-428b-8074-0536b36a8618` (*Software Engineering*).
- **Ожидаемый ответ:** `200 OK`.

#### `POST /api/categories` — Создать категорию
- **Доступ:** `ADMIN`. Имя категории уникально без учёта регистра.
- **Request Body:**
```json
{
  "name": "Java & JVM",
  "description": "Books on Java language internals, concurrency, and Spring ecosystem."
}
```
- **Ожидаемый ответ:** `201 Created`. Сохраните `id` как `<NEW_CATEGORY_ID>`.

#### `PUT /api/categories/{id}` — Полное обновление категории
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<NEW_CATEGORY_ID>`.
- **Request Body:**
```json
{
  "name": "Java & JVM Engineering",
  "description": "Core Java, JVM tuning, concurrency, and Spring Boot architecture."
}
```
- **Ожидаемый ответ:** `200 OK`.

#### `PATCH /api/categories/{id}` — Частичное обновление категории
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<NEW_CATEGORY_ID>`.
- **Request Body:**
```json
{
  "description": "Updated description for Java & JVM Engineering books."
}
```
- **Ожидаемый ответ:** `200 OK`.

#### `DELETE /api/categories/{id}` — Удалить категорию
- **Доступ:** `ADMIN`. Запрещено удалять категорию, на которую ссылаются книги (`409 Conflict`).
- **Path-параметр `id`:** `<NEW_CATEGORY_ID>`.
- **Ожидаемый ответ:** `204 No Content`.

---

### 5.3. Каталог книг (`Books`)

#### `GET /api/books` — Поиск, фильтрация и пагинация каталога
- **Доступ:** `Public`. Возвращает вычисленную доступность по физическим копиям (`totalCopies`, `availableCopies`, `reservedCopies`, `loanedCopies`).
- **Query-параметры (любая комбинация):**
  - `query`: `Clean` (поиск по названию/ISBN/автору)
  - `isbn`: `978-0132350884`
  - `authorId`: `668185b4-149a-4380-8c83-a1ea1e3a9455`
  - `categoryId`: `fa791007-889a-428b-8074-0536b36a8618`
  - `publicationYear`: `2008`
  - `availableOnly`: `true`
  - `includeArchived`: `false`
  - `page`: `0`, `size`: `10`, `sort`: `title,asc`
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/books/{id}` — Карточка книги и доступность
- **Доступ:** `Public`.
- **Path-параметр `id`:** `0970e781-37d5-47f1-bd7e-4454c90d0e4b` (*Clean Code*).
- **Ожидаемый ответ:** `200 OK`.

#### `POST /api/books` — Добавить книгу в каталог
- **Доступ:** `ADMIN`. ISBN должен быть валидным ISBN-10 / ISBN-13 и уникальным; `publicationYear` от `1450` до `2100`.
- **Request Body** (используйте существующие `authorId`/`categoryId` или созданные `<NEW_AUTHOR_ID>`/`<NEW_CATEGORY_ID>`):
```json
{
  "isbn": "978-0134685991",
  "title": "Effective Java",
  "description": "Definitive best-practice guide to the Java platform, 3rd Edition.",
  "publisher": "Addison-Wesley",
  "publicationYear": 2018,
  "authorId": "668185b4-149a-4380-8c83-a1ea1e3a9455",
  "categoryId": "fa791007-889a-428b-8074-0536b36a8618"
}
```
- **Ожидаемый ответ:** `201 Created` (у новой книги `totalCopies: 0`, пока не добавлены физические экземпляры). Сохраните `id` как `<NEW_BOOK_ID>`.

#### `PUT /api/books/{id}` — Полное обновление книги
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<NEW_BOOK_ID>`.
- **Request Body:**
```json
{
  "isbn": "978-0134685991",
  "title": "Effective Java (3rd Edition)",
  "description": "Updated edition covering Java 7, 8, and 9 best practices.",
  "publisher": "Addison-Wesley Professional",
  "publicationYear": 2018,
  "authorId": "668185b4-149a-4380-8c83-a1ea1e3a9455",
  "categoryId": "fa791007-889a-428b-8074-0536b36a8618"
}
```
- **Ожидаемый ответ:** `200 OK`.

#### `PATCH /api/books/{id}` — Частичное обновление книги
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<NEW_BOOK_ID>`.
- **Request Body:**
```json
{
  "description": "Comprehensive Java best practices handbook for backend engineers."
}
```
- **Ожидаемый ответ:** `200 OK`.

#### `DELETE /api/books/{id}` — Удаление / архивация книги
- **Доступ:** `ADMIN`. Если у книги есть исторические брони/займы, выполняется мягкое архивирование (`archived: true`); при активных бронях/займах возвращается конфликт.
- **Path-параметр `id`:** `<NEW_BOOK_ID>`.
- **Ожидаемый ответ:** `204 No Content`.

---

### 5.4. Физический инвентарь (`Physical Inventory`)

#### `POST /api/books/{bookId}/copies` — Добавить физический экземпляр книги
- **Доступ:** `ADMIN`. Если по книге есть ожидающие в очереди `WAITING`, новая копия автоматически переводит первую бронь в `READY_FOR_PICKUP`.
- **Path-параметр `bookId`:** `<NEW_BOOK_ID>` (или `0970e781-37d5-47f1-bd7e-4454c90d0e4b`).
- **Request Body** (допустимы латиница, цифры, `.`, `_`, `-`):
```json
{
  "inventoryCode": "BF-EJ-001"
}
```
- **Ожидаемый ответ:** `201 Created`, статус `AVAILABLE`. Сохраните `id` как `<COPY_ID>`.

#### `GET /api/books/{bookId}/copies` — Список физических копий книги
- **Доступ:** `USER` / `ADMIN`.
- **Path-параметр `bookId`:** `0970e781-37d5-47f1-bd7e-4454c90d0e4b`.
- **Ожидаемый ответ:** `200 OK` (список копий `BF-CC-001`, `BF-CC-002` с их UUID и статусами).

#### `GET /api/copies/{id}` — Получить копию по ID
- **Доступ:** `USER` / `ADMIN`.
- **Path-параметр `id`:** `<COPY_ID>`.
- **Ожидаемый ответ:** `200 OK`.

#### `PATCH /api/copies/{id}/status` — Изменить статус копии
- **Доступ:** `ADMIN`. Разрешены ручные переходы между `AVAILABLE`, `MAINTENANCE`, `LOST`. Ручной перевод в `RESERVED` или `LOANED` запрещён (`422`).
- **Path-параметр `id`:** `<COPY_ID>`.
- **Request Body:**
```json
{
  "status": "MAINTENANCE"
}
```
*(Вернуть в оборот: `{ "status": "AVAILABLE" }` — автоматически выделит копию следующему в FIFO-очереди, если очередь не пуста.)*
- **Ожидаемый ответ:** `200 OK`.

#### `DELETE /api/copies/{id}` — Удалить физическую копию
- **Доступ:** `ADMIN`. Нельзя удалить копию в статусе `RESERVED` или `LOANED`.
- **Path-параметр `id`:** `<COPY_ID>`.
- **Ожидаемый ответ:** `204 No Content`.

---

### 5.5. Бронирования и FIFO-очередь (`Reservations`)

> Работает для `USER` и `ADMIN`. Бизнес-правила: максимум **3 активных бронирования** на пользователя, запрет дубликата активной брони на ту же книгу, срок забора `READY_FOR_PICKUP` — **48 часов**.

#### `POST /api/reservations` — Забронировать книгу
- **Доступ:** `USER` / `ADMIN`.
- **Что происходит:** если есть свободная копия (`AVAILABLE`), она атомарно резервируется (`RESERVED`) и бронь сразу получает статус **`READY_FOR_PICKUP`**; если свободных копий нет — пользователь встаёт в FIFO-очередь со статусом **`WAITING`** и номером `queuePosition`.
- **Request Body:**
```json
{
  "bookId": "0970e781-37d5-47f1-bd7e-4454c90d0e4b"
}
```
- **Ожидаемый ответ:** `201 Created`. Сохраните `id` как `<RESERVATION_ID>` и `assignedBookCopyId` (если статус `READY_FOR_PICKUP`).

#### `GET /api/reservations/my` — Мои бронирования
- **Доступ:** `USER` / `ADMIN`.
- **Query-параметры (опционально):** `status` (`WAITING`, `READY_FOR_PICKUP`, `FULFILLED`, `CANCELLED`, `EXPIRED`), `page = 0`, `size = 10`.
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/reservations/{id}` — Детали бронирования
- **Доступ:** владелец брони или `ADMIN` (чужая бронь вернёт `403`).
- **Path-параметр `id`:** `<RESERVATION_ID>`.
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/books/{bookId}/queue` — Статус FIFO-очереди по книге
- **Доступ:** `USER` / `ADMIN`.
- **Path-параметр `bookId`:** `0970e781-37d5-47f1-bd7e-4454c90d0e4b`.
- **Ожидаемый ответ:** `200 OK` (размер очереди, доступные копии, позиция текущего пользователя).

#### `DELETE /api/reservations/{id}` — Отменить своё бронирование
- **Доступ:** владелец брони или `ADMIN`. Освобождает копию и автоматически передаёт её следующему пользователю в FIFO-очереди.
- **Path-параметр `id`:** `<RESERVATION_ID>`.
- **Ожидаемый ответ:** `200 OK` (или `204` — бронь переходит в `CANCELLED`).

---

### 5.6. Администрирование бронирований (`Admin Reservations`, только `ADMIN`)

#### `GET /api/admin/reservations` — Все бронирования библиотеки
- **Доступ:** `ADMIN`.
- **Query-параметры (опционально):** `status = READY_FOR_PICKUP`, `bookId`, `userId`, `page = 0`, `size = 20`.
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/admin/reservations/queue/{bookId}` — Полная FIFO-очередь книги
- **Доступ:** `ADMIN`.
- **Path-параметр `bookId`:** `0970e781-37d5-47f1-bd7e-4454c90d0e4b`.
- **Ожидаемый ответ:** `200 OK`, упорядоченный список активных броней.

#### `PATCH /api/admin/reservations/{id}/cancel` — Административная отмена брони
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<RESERVATION_ID>`.
- **Ожидаемый ответ:** `200 OK` (`status: "CANCELLED"`), копия освобождается или передаётся следующему в очереди.

---

### 5.7. Выдача, возврат и статистика (`Admin Loans & Statistics`, только `ADMIN`)

#### `POST /api/admin/loans/issue` — Выдать книгу читателю
- **Доступ:** `ADMIN`. Поддерживает **два режима**:

**Вариант A — Выдача по готовой брони (`READY_FOR_PICKUP`):**
Переводит бронь в `FULFILLED`, копию в `LOANED`, создаёт займ `ACTIVE` на 14 дней.
```json
{
  "userId": "<USER_ID>",
  "reservationId": "<RESERVATION_ID>"
}
```

**Вариант B — Прямая выдача без брони (если есть `AVAILABLE` копия и очередь пуста):**
```json
{
  "userId": "<USER_ID>",
  "bookId": "52a0126f-2788-41ea-9837-8e1ccf5d056d"
}
```
*(Также можно явно указать `"bookCopyId": "<COPY_ID>"`.)*
- **Ожидаемый ответ:** `201 Created`. Сохраните `id` как `<LOAN_ID>`.

---

#### `POST /api/admin/loans/{id}/return` и `PATCH /api/admin/loans/{id}/return` — Оформить возврат книги
- **Доступ:** `ADMIN`. Оба HTTP-метода выполняют одну операцию: переводят займ в `RETURNED`, фиксируют `returnedAt`, возвращают копию в `AVAILABLE` и при наличии очереди автоматически назначают её следующему в FIFO.
- **Path-параметр `id`:** `<LOAN_ID>`.
- **Ожидаемый ответ:** `200 OK` (`status: "RETURNED"`).

---

#### `GET /api/admin/loans` — Список всех займов
- **Доступ:** `ADMIN`.
- **Query-параметры (опционально):** `status` (`ACTIVE`, `RETURNED`, `OVERDUE`), `userId`, `bookId`, `page = 0`, `size = 20`.
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/admin/loans/{id}` — Детали займа по ID
- **Доступ:** `ADMIN`.
- **Path-параметр `id`:** `<LOAN_ID>`.
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/admin/loans/overdue` — Список просроченных займов
- **Доступ:** `ADMIN`.
- **Query-параметры (опционально):** `page = 0`, `size = 20`.
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/admin/loans/statistics` и `GET /api/admin/statistics` — Живая статистика библиотеки
- **Доступ:** `ADMIN`.
- **Куда вводить:** параметров нет → **Execute**.
- **Ожидаемый ответ:** `200 OK` (`totalBooks`, `totalCopies`, `availableCopies`, `activeReservations`, `readyReservations`, `activeLoans`, `overdueLoans` и др.).

---

### 5.8. Займы читателя (`Loans`)

#### `GET /api/loans/my` — Моя история займов
- **Доступ:** `USER` / `ADMIN`.
- **Query-параметры (опционально):** `status` (`ACTIVE`, `RETURNED`, `OVERDUE`), `page = 0`, `size = 10`.
- **Ожидаемый ответ:** `200 OK`.

#### `GET /api/loans/{id}` — Детали займа
- **Доступ:** владелец займа или `ADMIN`.
- **Path-параметр `id`:** `<LOAN_ID>`.
- **Ожидаемый ответ:** `200 OK`.

#### `POST /api/loans/{id}/renew` — Продлить активный займ (+7 дней)
- **Доступ:** владелец займа или `ADMIN`.
- **Бизнес-правила:** максимум **2 продления** (`renewalCount < 2`), запрещено продлевать возвращённые или просроченные займы, запрещено продлевать если другой читатель ждёт эту книгу в очереди `WAITING`.
- **Path-параметр `id`:** `<LOAN_ID>`.
- **Ожидаемый ответ:** `200 OK` (`renewalCount` увеличивается на `1`, `dueDate` сдвигается на `+7 дней`).

---

## 6. Проверка защиты и бизнес-ограничений (негативные кейсы)

| Что проверить | Запрос | Ожидаемый HTTP-статус |
| --- | --- | --- |
| Доступ без токена | Нажмите **Authorize → Logout**, затем вызовите `GET /api/users/me` | `401 Unauthorized` |
| Доступ `USER` в админку | Войдите как `USER`, вызовите `GET /api/admin/loans/statistics` или `POST /api/books` | `403 Forbidden` |
| Слабый пароль при регистрации | `POST /api/auth/register` с `"password": "123"` | `400 Bad Request` (с `fieldErrors`) |
| Дубликат email | Повторный `POST /api/auth/register` с тем же email | `409 Conflict` |
| Дубликат активной брони | Повторный `POST /api/reservations` тем же юзером на ту же книгу | `409 Conflict` |
| Ручной перевод копии в `LOANED` | `PATCH /api/copies/{id}/status` с `{ "status": "LOANED" }` | `422 Unprocessable Entity` |
| Удаление автора с книгами | `DELETE /api/authors/668185b4-149a-4380-8c83-a1ea1e3a9455` | `409 Conflict` |
| Проверка балансировки нагрузки | Вызовите `GET /api/books` 2 раза подряд и посмотрите заголовок ответа **`x-service-instance`** | Чередуется `library-service-1` ↔ `library-service-2` |
