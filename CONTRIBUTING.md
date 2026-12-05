# Contributing to TechNova AI

Thank you for your interest in contributing to TechNova AI!

## Local Development Setup

1. **Prerequisites**: JDK 17+, Maven 3.9+ (or Docker).
2. **Clone & configure**:
   ```bash
   git clone https://github.com/shashankshashank4023-cmyk/technova-ai.git
   cd technova-ai
   cp .env.example .env
   ```
3. **Run tests**:
   ```bash
   mvn verify
   ```
4. **Start locally**:
   ```bash
   export ANTHROPIC_API_KEY=your_key
   mvn spring-boot:run
   ```

## Pull Request Guidelines

- Keep changes focused and well-tested; add JUnit 5 tests in `src/test/java/com/technova/` for new backend logic.
- Ensure `mvn -B verify` passes locally before opening a PR.
- Never commit secrets, API keys, or `.env` files.
- Preserve input validation, rate limiting, and XXE/XSS protections across controllers and services.
