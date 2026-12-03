# Repository Guidelines

## Project Structure & Module Organization
This is a Java 17, Spring Boot 3.3 REST API using Gradle and Spring Data JPA.
- `src/main/java/vn/rikkei/helpdesk/`: feature packages `ticket/`, `article/`, shared errors and pagination in `common/`, and the AI implementation area in `ai/`.
- `src/main/resources/`: application configuration, `schema.sql`, and seed data in `data.sql`. No frontend assets are currently present.
- `src/test/java/vn/rikkei/helpdesk/`: automated tests, including the supplied smoke tests.
- `bai_lam.md`: assessment report, defect evidence, system prompt, and AI usage log.

## Build, Test, and Development Commands
Use JDK 17 or a compatible newer JDK and the checked-in Gradle wrapper. From PowerShell:
- `.\gradlew.bat bootRun`: start the API at `http://localhost:8080`.
- `.\gradlew.bat test`: run all JUnit tests; reports appear in `build/reports/tests/test/`.
- `.\gradlew.bat bootJar`: build the executable `build/libs/helpdesk.jar`.
- `java -jar build/libs/helpdesk.jar`: run the packaged application.
On macOS/Linux, substitute `./gradlew` for `.\gradlew.bat`.

## Coding Style & Naming Conventions
Use four-space indentation and UTF-8. Follow existing `UpperCamelCase` class names, `lowerCamelCase` methods/fields, and `UPPER_SNAKE_CASE` constants. Keep feature code together; use constructor injection and request/response records where appropriate. Preserve specified endpoint paths, JSON fields, error codes, and existing database tables/columns. No formatter or lint plugin is configured. Retain existing dependencies; justify additions in `bai_lam.md`.

## Testing Guidelines
Use JUnit 5 with Spring Boot Test and MockMvc, or focused service tests. Name classes `*Test` and mirror production packages. Never modify or delete `TuKiemTraTest.java`. Add at least three tests, including coverage of a new section 4.2 feature. Cover defect regressions, validation, state transitions, and SLA boundaries. Isolate database mutations with transactions or context resets. AI tests must use a local fake LLM, never real credentials or external services. No percentage coverage gate is configured.

## Commit & Pull Request Guidelines
This checkout has no Git metadata, so historical conventions cannot be verified. Use small, imperative commits such as `Fix ticket status transitions`. Commit and push after each completed requirement. PR descriptions should identify affected requirements, explain behavior changes, link relevant issues, and include test results.

## Configuration & Assessment Notes
H2 data resets at startup; avoid hardcoded sample IDs/counts. Read LLM settings from `llm.*` configuration. Keep API keys outside tracked files; Spring Boot does not automatically load `.env`. Record actual AI interactions and verification in `bai_lam.md`, including at least five complete log entries.
