<div align="center">
  <img src="src/main/resources/static/brand/wordmark.svg" alt="TechNova AI" width="320" />
  <p><strong>A live-data-grounded AI assistant that shows its sources, verifies its own answers, reads your files, builds downloadable projects, and generates photorealistic images.</strong></p>

  <p>
    <a href="https://technova-ai-production.up.railway.app"><img src="https://img.shields.io/badge/Live%20App-Railway-0B0D0E?logo=railway&logoColor=white" alt="Live App" /></a>
    <a href="https://github.com/shashankshashank4023-cmyk/technova-ai/actions/workflows/ci.yml"><img src="https://github.com/shashankshashank4023-cmyk/technova-ai/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
    <img src="https://img.shields.io/badge/Java-17-orange?logo=openjdk&logoColor=white" alt="Java 17" />
    <img src="https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F?logo=springboot&logoColor=white" alt="Spring Boot 3.3.5" />
    <img src="https://img.shields.io/badge/Docker-Ready-2496ED?logo=docker&logoColor=white" alt="Docker Ready" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="MIT License" /></a>
  </p>

  <p>
    <strong>Live Backend &amp; Web App:</strong> <a href="https://technova-ai-production.up.railway.app">https://technova-ai-production.up.railway.app</a>
  </p>
</div>

---

TechNova AI is a full-stack application built on **Java 17 and Spring Boot 3** with a zero-build vanilla JS frontend. Instead of guessing from stale training weights, TechNova continuously ingests real-time market, crypto, weather, and news data into its own SQL database, grounds responses in that data plus live web search, cross-checks complex reasoning with a dual-solver + reviewer pipeline, and tracks measured answer quality.

---

## Why TechNova AI Stands Out

| Typical Chatbot | TechNova AI |
|---|---|
| Guesses live facts from static training weights | Grounds answers in **server-collected live data** (with timestamps), then **live web search with source citations** |
| Claims accuracy without measurement | **Measures accuracy continuously**: thumbs feedback & latency analytics feed a live *Answer quality* dashboard |
| Single-pass generation | **Think mode** runs two independent reasoning passes + a strict reviewer that re-derives discrepancies |
| Plain text replies only | **Build mode** (architect plan, file tree, full code blocks, **browser-built `.zip` download**), **Create mode** (multi-provider images & writing), and **multimodal attachments** (images, PDF, DOCX, code) |
| Stateless between prompts | **Threshold alerts** monitor FX, crypto, and weather and notify you in chat when triggered |

---

## Core Capabilities

### Four Specialized Modes
- **Chat** — Grounded, cited everyday answers with follow-up chips and inline quizzes.
- **Think** — Dual independent solvers + reviewer cross-check (`AGREE` vs `RESOLVED` transparency).
- **Build** — Full project architecture, file tree, complete runnable files with Copy/Save, and one-click **Download project (.zip)**.
- **Create** — Photorealistic & stylized image generation (Square, Portrait, Wide) plus polished long-form writing.

### Live Data Hub & Grounding Pipeline
- Scheduled ingestion pipeline stores **USD/EUR/GBP to INR**, **Bitcoin & Ethereum (INR)**, **city weather**, and **RSS news headlines**, powering 24h change calculations and sparklines.
- Strict grounding hierarchy: **TechNova Data Store -> Live Web Search -> Model Knowledge**, displaying timestamps, source links, and confidence level.
- **Today's Briefing** summarizes stored server data with zero extrapolation.
- **Double-check mode** runs a dedicated fact-checking pass on top of the answer.

### Voice Assistant (Low-Latency Streaming)
- Streams spoken responses sentence-by-sentence from a fast voice model for sub-second first-word playback.
- Handles device-local instant answers (time, date, arithmetic, stored rates/weather) with zero network latency.
- Supports English (India & US), Hindi, Kannada, Tamil, and Telugu.

### Multimodal Attachments & Multi-Provider Image Generation
- Attach **PNG, JPEG, GIF, WebP, PDF, DOCX, and 30+ code/text formats** via picker, drag-and-drop, or clipboard paste.
- Safe image prompt rewriting & content filtering across **Azure OpenAI, Gemini, OpenAI, or free FLUX fallback**, stored in SQL and served from origin.

---

## Architecture

```mermaid
flowchart LR
    UI["Browser UI (Zero-Build ES Modules + PWA)"] -->|REST + SSE| API["Spring Boot 3 API"]
    API --> ANS["AnswerService (Data Store + Web Search + Think + Verify)"]
    API --> FILES["FileService (Magic-Byte Validation, Vision/PDF, XXE-Safe DOCX)"]
    API --> IMG["ImageService (Azure / Gemini / OpenAI / FLUX)"]
    API --> VOICE["SSE Voice Stream (Fast Model)"]
    LIVE["LiveDataService (Scheduled Pipeline)"] --> DB[("SQL: H2 or PostgreSQL")]
    ANS --> DB
    FILES --> DB
    IMG --> DB
    API --> CONV{{"ConversationStore"}}
    CONV --> MONGO[("MongoDB (Optional)")]
    CONV --> DB
    ANS --> CLAUDE["Anthropic Messages API"]
    LIVE --> SRC["Open ER-API, CoinGecko, Open-Meteo, RSS Feeds"]
```

**Storage design:** SQL (H2 embedded by default, PostgreSQL in production) stores live readings, headlines, alerts, feedback, cached answers, uploaded files, generated images, and analytics logs. Chat history uses **SQL** by default or **MongoDB** when the `mongo` profile is active.

---

## Quick Start (Local)

**Requirements:** JDK 17+ and Maven 3.9+ (or Docker).

```bash
git clone https://github.com/shashankshashank4023-cmyk/technova-ai.git
cd technova-ai
cp .env.example .env

export ANTHROPIC_API_KEY=your_key        # PowerShell: $env:ANTHROPIC_API_KEY="your_key"
mvn spring-boot:run
```

Open `http://localhost:8080`. Run the unit test suite anytime with:

```bash
mvn -B verify
```

### Optional: MongoDB Chat History

```bash
docker compose up -d mongo
SPRING_PROFILES_ACTIVE=mongo MONGODB_URI=mongodb://localhost:27017/technova mvn spring-boot:run
```

### Run with Docker

```bash
docker build -t technova-ai .
docker run -p 8080:8080 -e ANTHROPIC_API_KEY=your_key technova-ai
```

---

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `ANTHROPIC_API_KEY` | none | Required for AI chat, voice, and prompt enhancement |
| `ANTHROPIC_MODEL` | `claude-sonnet-5-5` | Main reasoning model |
| `ANTHROPIC_VOICE_MODEL` | `claude-haiku-5-5` | Fast streaming voice model (falls back to main model) |
| `AZURE_OPENAI_ENDPOINT`, `AZURE_OPENAI_KEY`, `AZURE_OPENAI_IMAGE_DEPLOYMENT` | none | Realistic images via Azure OpenAI (highest priority) |
| `GEMINI_API_KEY`, `OPENAI_API_KEY` | none | Realistic images via Gemini or OpenAI |
| `IMAGE_PROVIDER` | `auto` | `auto`, `azure`, `gemini`, `openai`, or `flux` |
| `SPRING_PROFILES_ACTIVE` | none | `postgres` and/or `mongo` |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | none | PostgreSQL connection (also auto-reads `PGHOST`/`PGPORT`/`PGDATABASE`/`PGUSER`/`PGPASSWORD`) |
| `MONGODB_URI` | none | MongoDB connection string (with `mongo` profile) |
| `LIVE_REFRESH` | `PT10M` | Live-data refresh interval (ISO-8601 duration) |
| `LIVE_CITIES` | Bengaluru, Mumbai, Delhi | `Name:lat:lon,...` |
| `LIVE_NEWS_FEEDS` | Google News India RSS | Comma-separated RSS URLs |
| `LIVE_RETENTION_DAYS` | `30` | Retention window for time-series readings |
| `RATE_LIMIT_PER_MINUTE` | `30` | Per-IP rate limit on paid endpoints |

See [`.env.example`](.env.example) for a complete template.

---

## API Reference

| Domain | Endpoints |
|---|---|
| **Chat & Voice** | `POST /api/chat` (`chat`, `think`, `build`, `create`), `POST /api/chat/stream` (SSE), `POST /api/voice/warm`, `POST /api/quiz` |
| **Files** | `POST /api/files` (multipart), `DELETE /api/files/{id}` |
| **Images** | `POST /api/image`, `GET /api/images/{id}` |
| **Live Data & Briefing** | `GET /api/live/summary`, `GET /api/live/series`, `GET /api/live/headlines`, `GET /api/briefing` |
| **Alerts** | `POST /api/alerts`, `GET /api/alerts`, `DELETE /api/alerts/{id}`, `GET /api/alerts/due` |
| **History** | `GET /api/conversations`, `POST /api/conversations`, `GET /api/conversations/{id}`, `DELETE /api/conversations/{id}` (`X-Client-Id`) |
| **Quality & Health** | `POST /api/feedback`, `GET /api/metrics`, `GET /api/knowledge`, `GET /api/health`, `GET /actuator/health` |

---

## Deployment

### Deploy on Railway
Included [`railway.toml`](railway.toml) and [`Dockerfile`](Dockerfile) configure Docker builds and `/api/health` checks automatically:
1. Create a Railway project from this GitHub repository and add a **PostgreSQL** service.
2. Set `SPRING_PROFILES_ACTIVE=postgres`, link Postgres variables (`PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD`), and add `ANTHROPIC_API_KEY`.
3. Generate a public domain in Railway Networking.

### Deploy on Render (One-Click Blueprint)
1. In Render, choose **New -> Blueprint** and select this repository ([`render.yaml`](render.yaml)).
2. Enter `ANTHROPIC_API_KEY` when prompted and click **Apply**.
3. Verify `/api/health` once the Docker build finishes.

---

## Security & Engineering Practices

- **Zero secrets in code**: All API keys and DB credentials come from environment variables.
- **Per-IP rate limiting**: `RateLimitFilter` protects paid inference, upload, and image endpoints.
- **Magic-byte file validation**: `FileService` validates actual file signatures rather than trusting filenames, sanitizes names, and parses DOCX XML with XXE protections enabled.
- **Prompt injection boundary**: Uploaded files are scoped per anonymous `X-Client-Id` and explicitly marked as untrusted data.
- **XSS-safe rendering**: Frontend markdown escapes HTML first and restricts links to `http`/`https`.
- **MongoDB key sanitization**: `ConversationController` strips unsafe keys before persistence.
- **Hardened container**: Non-root user (`uid 1001`) with JVM memory flags tuned for constrained cloud instances.
- **Automated CI**: GitHub Actions runs `mvn -B verify` on every push to `main` and every pull request.

---

## Project Structure

```text
technova-ai/
├── .github/
│   ├── ISSUE_TEMPLATE/
│   ├── PULL_REQUEST_TEMPLATE.md
│   └── workflows/ci.yml
├── src/
│   ├── main/java/com/technova/     # Controllers, services, JPA/Mongo entities & repos
│   ├── main/resources/             # application*.properties & static/ (UI, CSS, JS, PWA assets)
│   └── test/java/com/technova/     # JUnit 5 unit tests
├── Dockerfile
├── railway.toml
├── render.yaml
├── docker-compose.yml
├── pom.xml
├── CONTRIBUTING.md
├── SECURITY.md
└── LICENSE
```

---

## Contributing & License

Contributions are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md) and [SECURITY.md](SECURITY.md).
Licensed under the [MIT License](LICENSE).
