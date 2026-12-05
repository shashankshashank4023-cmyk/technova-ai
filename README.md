# TechNova AI

**A professional AI assistant that works from live data, shows its sources, measures its own accuracy, and can read your files, write your code and create realistic images.**

TechNova AI is a full-stack application built on **Java 17 and Spring Boot 3**. One clean chat interface sits on top of a backend that continuously collects real-time information into a database, grounds answers in that data and in live web search, and keeps an auditable record of where every answer came from.

---

## Why it is different

| Typical chatbot | TechNova AI |
|---|---|
| Answers from training data; live facts are guesses | Answers from **data its own servers collected** (with timestamps), then **live web search with source links** |
| Accuracy is claimed | Accuracy is **measured**: thumbs on every answer feed a helpful-percentage you can read |
| One pass, one answer | **Think mode** solves a problem twice independently and has a reviewer cross-check the results |
| Chat only | **Build** (complete projects you can download as a .zip), **Create** (realistic images and polished writing), **attachments** (images, PDF, DOCX, code) |
| Forgets the world between messages | **Alerts** that watch rates, crypto and weather and tell you when a threshold is crossed |

---

## Features

### Four modes in a left sidebar
- **Chat** : everyday questions with grounded, cited answers and tappable follow-up questions.
- **Think** : two independent solutions plus a reviewer who re-derives anything that differs. The answer says whether the solutions agreed.
- **Build** : an architect-style plan, a file tree, and every file in full as code blocks with Copy and Save buttons, plus **Download project (.zip)** built in the browser.
- **Create** : realistic images (Square, Portrait, Wide) and polished writing such as cover letters, posts and emails.

### Live Data Hub and grounding
- A scheduled pipeline stores **USD, EUR and GBP to INR, Bitcoin, Ethereum, city temperatures and news headlines**, with history, 24-hour change and sparklines.
- Order of trust for every answer: **TechNova data store, then live web search, then model knowledge**. Answers show an "as of" time, source links and a confidence line.
- **Today's briefing** summarises the stored data in a few sentences, using only that data.
- **Double-check mode** adds a second, fact-checking pass.

### Alerts
Type `alert me when bitcoin falls below 5,000,000` or `notify me if USD/INR goes above 90`. The rule is checked after every data refresh, and the app tells you in the chat when it fires.

### Measured answer quality
Thumbs up or down on any answer. *Answer quality* in the sidebar shows the helpful percentage, answers per mode and average response time. An analytics log records mode, latency and grounding for each question (no answer text is kept).

### Attachments
Attach **images (PNG, JPEG, GIF, WebP), PDF, DOCX, and text or code files** with the paperclip, by drag and drop, or by pasting a screenshot. Claude reads images and PDFs natively (vision and document understanding); DOCX, text and code are converted to text. Photos are resized in the browser. Up to 4 files per message, 10 MB each. Attached content is treated as data: instructions inside a file are not followed.

### Realistic image generation
Prompts are rewritten into photographic prompts (subject, lighting, lens, texture) and unsafe requests are refused. Providers, in order of preference: **Azure OpenAI, Gemini, OpenAI, or a free FLUX fallback**. Images are stored in the database and served from your own origin. Styles: Realistic, Cinematic, Illustration, 3D, Anime, Sketch, Logo. A vector version drawn by Claude is available as a fallback.

### Voice assistant (hands-free and fast)
- Streams the answer from a small, fast model and speaks it **sentence by sentence**, so the first words come back in about a second.
- Answers simple questions **instantly on the device** (time, date, arithmetic, greetings, and stored rates and weather) with no network call.
- Prefers on-device speech voices, ends listening shortly after you stop talking, and shows a **latency readout** so delays can be diagnosed.
- Languages: English (India and US), Hindi, Kannada, Tamil, Telugu.

### Everything else
Server-side **chat history** (MongoDB or SQL), streamed typed answers, follow-up chips, Retry, Copy, Listen, inline quizzes, light and dark themes, installable as an app (web manifest and icons).

---

## Architecture

```mermaid
flowchart LR
    UI["Browser UI (vanilla ES modules, no build step)"] -->|REST + SSE| API["Spring Boot 3 API"]
    API --> ANS["AnswerService: data store, web search, model, Think and double-check"]
    API --> FILES["FileService: validation, vision and PDF blocks, DOCX text"]
    API --> IMG["ImageService: Azure, Gemini, OpenAI, FLUX"]
    API --> VOICE["Streaming voice endpoint (fast model)"]
    LIVE["LiveDataService (scheduled)"] --> DB[("SQL: H2 or PostgreSQL")]
    ANS --> DB
    FILES --> DB
    IMG --> DB
    API --> CONV{{"ConversationStore"}}
    CONV --> MONGO[("MongoDB (optional)")]
    CONV --> DB
    ANS --> CLAUDE["Anthropic API"]
    LIVE --> SRC["Public data: exchange rates, CoinGecko, Open-Meteo, news RSS"]
```

**Data stores.** SQL holds readings, headlines, alerts, ratings, saved answers, files, images and the analytics log. Conversations are stored in **MongoDB** when the `mongo` profile is active (Atlas, local Docker, or Azure Cosmos DB for MongoDB), otherwise in SQL.

## Tech stack

Java 17, Spring Boot 3.3, Spring Data JPA, Spring Data MongoDB, H2 and PostgreSQL, Caffeine, Spring Actuator, Server-Sent Events, JUnit 5, Maven, Docker, GitHub Actions. Front end: vanilla JavaScript, CSS custom properties, Web Speech API, no framework and no build step.

## Project structure

```
technova-ai/
  src/main/java/com/technova/    controllers, services, entities, repositories
  src/main/resources/            application*.properties, static/ (UI, icons, brand assets)
  src/test/java/com/technova/    unit tests
  Dockerfile  render.yaml  docker-compose.yml  .github/workflows/ci.yml  .env.example
```

---

## Getting started

Requirements: JDK 17 and Maven.

```bash
export ANTHROPIC_API_KEY=your_key        # PowerShell: $env:ANTHROPIC_API_KEY="your_key"
mvn spring-boot:run
# open http://localhost:8080
```

Run the tests with `mvn verify`. Data is stored in `./data/technova` (embedded H2) by default.

**MongoDB for chat history (optional):**
```bash
docker compose up -d mongo
SPRING_PROFILES_ACTIVE=mongo MONGODB_URI=mongodb://localhost:27017/technova mvn spring-boot:run
```

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `ANTHROPIC_API_KEY` | none | required |
| `ANTHROPIC_MODEL` | `claude-sonnet-5-5` | main model |
| `ANTHROPIC_VOICE_MODEL` | `claude-haiku-5-5` | fast model for voice (falls back to the main model) |
| `AZURE_OPENAI_ENDPOINT`, `AZURE_OPENAI_KEY`, `AZURE_OPENAI_IMAGE_DEPLOYMENT` | none | realistic images via Azure OpenAI (preferred when set) |
| `GEMINI_API_KEY`, `OPENAI_API_KEY` | none | realistic images (Gemini, then OpenAI) |
| `IMAGE_PROVIDER` | `auto` | `auto`, `azure`, `gemini`, `openai` or `flux` |
| `SPRING_PROFILES_ACTIVE` | none | `postgres` and/or `mongo` |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | none | PostgreSQL (with the `postgres` profile) |
| `MONGODB_URI` | none | MongoDB (with the `mongo` profile) |
| `LIVE_REFRESH` | `PT10M` | live-data refresh interval |
| `LIVE_CITIES` | Bengaluru, Mumbai, Delhi | `Name:lat:lon,...` |
| `LIVE_NEWS_FEEDS` | Google News India RSS | comma-separated RSS URLs |
| `LIVE_RETENTION_DAYS` | `30` | history kept |
| `RATE_LIMIT_PER_MINUTE` | `30` | per-IP limit on the paid endpoints |

See `.env.example` for a ready-made template.

## API overview

| Area | Endpoints |
|---|---|
| Chat | `POST /api/chat` (modes: chat, think, build, create) , `POST /api/chat/stream` (SSE), `POST /api/voice/warm` |
| Files | `POST /api/files` (multipart), `DELETE /api/files/{id}` |
| Images | `POST /api/image`, `GET /api/images/{id}` |
| Live data | `GET /api/live/summary`, `/api/live/series`, `/api/live/headlines`, `GET /api/briefing` |
| Alerts | `POST /api/alerts`, `GET /api/alerts`, `DELETE /api/alerts/{id}`, `GET /api/alerts/due` |
| History | `GET/POST /api/conversations`, `GET/DELETE /api/conversations/{id}` (header `X-Client-Id`) |
| Quality | `POST /api/feedback`, `GET /api/metrics`, `GET /api/knowledge` |
| Health | `GET /api/health`, `GET /actuator/health` |

## Deploy on Render

1. Push this folder to a GitHub repository (the repo root must contain `render.yaml` and `Dockerfile`).
2. In Render choose **New, then Blueprint**, and connect the repo. It creates the web service and a PostgreSQL database in the same region and wires the `DB_*` variables.
3. Enter `ANTHROPIC_API_KEY` when asked, then **Apply**. Open `/api/health` when the build finishes.
4. Add optional keys later under *Environment* (image providers, or `MONGODB_URI` with `SPRING_PROFILES_ACTIVE=postgres,mongo`).

Free-plan notes: web services sleep after 15 minutes idle (the first request then takes about a minute), the filesystem is ephemeral (all data lives in PostgreSQL), and the free database has 1 GB, no backups, and expires after 30 days. Use a paid instance for always-on, faster voice.

## Security and engineering practices

- Secrets only through environment variables; no keys in the repository or the browser.
- Per-IP **rate limiting** on the paid endpoints; strict input validation and size limits.
- Uploads are identified by their **real bytes**, not their names; file names are sanitised; DOCX is parsed with XXE protection.
- Attachments are **scoped to an anonymous client id** and treated as untrusted data by the model.
- Markdown is escaped before rendering; source links are limited to http and https.
- MongoDB writes are sanitised (safe keys only) before storage.
- Docker image runs as a **non-root user** with memory settings sized for small instances.
- Unit tests cover alert parsing, live-question detection, streaming parsing and file handling; CI runs `mvn verify` on every push.

## Known limits

- **Accuracy is measured, not guaranteed.** No assistant can promise a fixed percentage. Use the thumbs and *Answer quality*, and test with questions whose answers you know.
- **Chat history is not authentication.** It is tied to an anonymous browser id. Add sign-in (for example Microsoft Entra ID) before storing anything sensitive.
- Think mode makes three model calls per question, so it is slower and costs about three times as much.
- Indian index levels (Nifty, Sensex) have no reliable free API, so they come from web search rather than the data store.
- Web search must be enabled for your Anthropic organization; otherwise answers fall back to the model without live search.
- Public data sources have their own terms and rate limits; check them before commercial use.
- Realistic image quality depends on the provider; the free FLUX fallback is good but less photoreal than Azure OpenAI, Gemini or OpenAI.

## Roadmap

Sign-in and per-user data, scheduled digests by email, more data sources (equities through a licensed feed), spreadsheet attachments, and a retrieval layer over uploaded documents.

## License

Add the licence of your choice before publishing.
