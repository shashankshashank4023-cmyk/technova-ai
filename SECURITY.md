# Security Policy

## Reporting a Vulnerability

If you discover a security vulnerability in TechNova AI, please do **not** open a public issue.

Instead, report it privately via GitHub Security Advisories or email the maintainer directly so it can be investigated and patched before public disclosure.

## Built-in Security Practices

- **No secrets in source control**: All AI and database credentials are injected via environment variables.
- **Per-IP rate limiting**: Paid inference, file upload, and image endpoints are guarded by `RateLimitFilter`.
- **Byte-level upload validation**: Uploaded files are validated by magic bytes rather than extension alone, with filename sanitization and XXE-safe DOCX XML parsing.
- **Prompt injection defense**: Attached documents are explicitly delimited and treated as untrusted data.
- **XSS-safe markdown rendering**: Client-side markdown escapes HTML before rendering and restricts links to `http`/`https`.
- **Non-root container**: The production Docker image runs as an unprivileged user (`uid 1001`).
