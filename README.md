# SMS Expense Tracker (MVP v1 — Hybrid Architecture)

Offline-first Android SMS expense tracker paired with a Spring Boot 3 / PostgreSQL 16 backend.

## Architecture Highlights
- **Privacy by construction**: Raw SMS bodies stay exclusively on-device in Android Room (`raw_sms_body` is never uploaded in expense sync payloads). Only locally masked templates (`SmsMasker`) are sent when reporting unrecognized formats.
- **Single parser execution point**: Deterministic RE2J parsing (`:parser` pure-Kotlin JVM module) runs exclusively on Android. The backend validates, versions, and serves regex rules.
- **Exact integer money**: All monetary values are stored and transmitted in paise (`BIGINT` / `Long`).
- **Idempotent sync**: End-to-end deduplication via `UNIQUE (user_id, sms_fingerprint)` and client-generated UUIDs.

## Running Backend + PostgreSQL
```bash
docker compose up --build
```
Swagger UI: `http://localhost:8080/swagger-ui.html`

## Running Backend Tests
```bash
cd backend
./mvnw test
```

## Running Android Tests & Building Debug APK
```bash
cd android
./gradlew :parser:test :app:testDebugUnitTest :app:assembleDebug
```
