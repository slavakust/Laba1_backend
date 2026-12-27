# Сервис аренды автомобилей (Spring Boot, Security, JPA, Flyway, PostgreSQL 18)

[![CI](https://github.com/slavakust/Laba1_backend/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/slavakust/Laba1_backend/actions/workflows/ci.yml)

**ФИО:** Кустов Вячеслав Александрович

**Группа:** Б9124-02.03.01МО

**Предметная область:** Аренда автомобилей

## Требования к окружению

- **Java 25** (JDK или JRE 25)
- **PostgreSQL 18** (локально или через `compose.yaml`)
- **Docker** (для запуска БД через `compose.yaml` и интеграционных тестов на Testcontainers)
- **Maven 3.9+** (для локальной сборки и запуска тестов)

### Переменные окружения

| Переменная | Обязательна | По умолчанию | Описание |
| --- | --- | --- | --- |
| `DB_URL` | Нет | `jdbc:postgresql://localhost:5432/postgres` | JDBC URL подключения к PostgreSQL 18 |
| `DB_USER` | Нет | `postgres` | Пользователь БД |
| `DB_PASS` | Нет | `postgres` | Пароль пользователя БД |
| `SERVER_PORT` | Нет | `8080` | HTTP-порт приложения |
| `APP_ADMIN_USERNAME` | Нет* | *(пусто)* | Логин администратора, создаваемого при старте |
| `APP_ADMIN_PASSWORD` | Нет* | *(пусто)* | Пароль администратора, создаваемого при старте |

\* Задаются парой: при задании только одной переменной приложение завершит запуск с ошибкой. Без них учётная запись администратора не создаётся. Также поддерживаются стандартные переменные Spring Boot (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`).

## Запуск приложения из собранного JAR-файла

1. Запустите PostgreSQL 18:

```bash
docker compose up -d
```

2. Получите `http-starter-1.0-SNAPSHOT.jar`:
   - скачайте артефакт **`http-starter-jar`** из успешного запуска workflow **`CI`** во вкладке **Actions** и распакуйте архив;
   - либо соберите локально: `mvn -B package -DskipTests` (файл будет в `target/http-starter-1.0-SNAPSHOT.jar`).

3. Запустите приложение:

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

Миграции Flyway (`V1`–`V5`) применяются автоматически при старте.

4. Проверка работоспособности:

```bash
curl http://localhost:8080/ping
```

Полный набор сценариев проверки API (включая ошибочные сценарии и проверку ролей) находится в `requests.sh`.

## Запуск тестов

- `mvn -B test` — юнит-тесты и MockMvc-тесты без Docker и БД
- `mvn -B verify` — компиляция, юнит-тесты, интеграционные тесты с Testcontainers (`postgres:18.4-bookworm`) и сборка исполняемого JAR
