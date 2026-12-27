# Сервис аренды автомобилей (Backend)

[![CI](https://github.com/slavakust/Laba1_backend/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/slavakust/Laba1_backend/actions/workflows/ci.yml)

**ФИО:** Кустов Вячеслав Александрович

**Группа:** Б9124-02.03.01МО

**Предметная область:** Аренда автомобилей

## Расположение проекта

Исходный код приложения находится в директории [`2026-09/02-maven-and-http/http-starter`](2026-09/02-maven-and-http/http-starter).

## Требования к окружению

- **Java 25** (JDK или JRE 25)
- **PostgreSQL 18** (локально или через Docker Compose из `2026-09/02-maven-and-http/http-starter/compose.yaml`)
- **Docker** (для запуска PostgreSQL через `compose.yaml` и интеграционных тестов с Testcontainers)
- **Maven 3.9+** (только если вы собираете JAR и запускаете тесты локально)

### Переменные окружения

| Переменная | Обязательна | По умолчанию | Описание |
| --- | --- | --- | --- |
| `DB_URL` | Нет | `jdbc:postgresql://localhost:5432/postgres` | JDBC URL подключения к PostgreSQL 18 |
| `DB_USER` | Нет | `postgres` | Пользователь БД |
| `DB_PASS` | Нет | `postgres` | Пароль пользователя БД |
| `SERVER_PORT` | Нет | `8080` | HTTP-порт приложения |
| `APP_ADMIN_USERNAME` | Нет* | *(пусто)* | Логин администратора, создаваемого при старте |
| `APP_ADMIN_PASSWORD` | Нет* | *(пусто)* | Пароль администратора, создаваемого при старте |

\* Задаются парой: если указать только одну переменную, приложение завершит запуск с ошибкой. Без них учётная запись администратора автоматически не создаётся. Также поддерживаются стандартные переменные Spring Boot (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`).

## Запуск приложения из собранного JAR-файла

1. Запустите PostgreSQL 18 (пример через Docker Compose):

```bash
cd 2026-09/02-maven-and-http/http-starter
docker compose up -d
```

2. Получите исполняемый файл `http-starter-1.0-SNAPSHOT.jar`:
   - скачайте артефакт **`http-starter-jar`** из успешного запуска workflow **`CI`** во вкладке **Actions** репозитория и распакуйте архив;
   - либо соберите локально: `mvn -B package -DskipTests` (файл появится в `target/http-starter-1.0-SNAPSHOT.jar`).

3. Запустите приложение из JAR-файла:

**Linux / macOS:**

```bash
DB_URL="jdbc:postgresql://localhost:5432/postgres" \
DB_USER="postgres" \
DB_PASS="postgres" \
APP_ADMIN_USERNAME="admin" \
APP_ADMIN_PASSWORD="YourStrongPass123!" \
java -jar http-starter-1.0-SNAPSHOT.jar
```

**Windows (PowerShell):**

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/postgres"
$env:DB_USER = "postgres"
$env:DB_PASS = "postgres"
$env:APP_ADMIN_USERNAME = "admin"
$env:APP_ADMIN_PASSWORD = "YourStrongPass123!"
java -jar http-starter-1.0-SNAPSHOT.jar
```

При старте Flyway автоматически применит миграции `V1`–`V5`.

4. Проверьте работоспособность:

```bash
curl http://localhost:8080/ping
```

Полный сценарий проверки API (включая ошибочные запросы и проверку прав доступа) находится в `2026-09/02-maven-and-http/http-starter/requests.sh` (требуются те же `APP_ADMIN_USERNAME` и `APP_ADMIN_PASSWORD`).

## Запуск тестов

Из директории `2026-09/02-maven-and-http/http-starter`:

- `mvn -B test` — юнит-тесты и MockMvc-тесты без Docker и без БД
- `mvn -B verify` — полный цикл: компиляция, юнит-тесты, интеграционные тесты с Testcontainers (`postgres:18.4-bookworm`) и сборка исполняемого JAR
