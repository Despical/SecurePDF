<p align="center">
  <img src="src/main/resources/static/icon-512.png" width="96" alt="SecurePDF">
</p>

<h1 align="center">SecurePDF</h1>

<p align="center">
  <a href="https://github.com/Despical/SecurePDF/actions/workflows/ci.yml"><img src="https://github.com/Despical/SecurePDF/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://openjdk.org/projects/jdk/25/"><img src="https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white" alt="Java 25"></a>
  <a href="https://spring.io/projects/spring-boot"><img src="https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F?logo=springboot&logoColor=white" alt="Spring Boot 4.2"></a>
  <a href="https://www.postgresql.org/"><img src="https://img.shields.io/badge/PostgreSQL-18-4169E1?logo=postgresql&logoColor=white" alt="PostgreSQL 18"></a>
  <a href="https://redis.io/"><img src="https://img.shields.io/badge/Redis-8-FF4438?logo=redis&logoColor=white" alt="Redis 8"></a>
  <a href="https://vite.dev/"><img src="https://img.shields.io/badge/Vite-8-646CFF?logo=vite&logoColor=white" alt="Vite 8"></a>
  <a href="https://www.typescriptlang.org/"><img src="https://img.shields.io/badge/TypeScript-7-3178C6?logo=typescript&logoColor=white" alt="TypeScript 7"></a>
  <a href="docker-compose.yml"><img src="https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white" alt="Docker Compose"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue" alt="GPL-3.0"></a>
</p>

<p align="center">
  Open any PDF without the malware.<br>
  SecurePDF strips scripts, hidden attachments and booby-trapped actions out of a PDF,
  rebuilds the file and lets you read it right in the browser.
</p>

<p align="center">
  <a href="https://pdf.despical.dev">pdf.despical.dev</a> ·
  <a href="https://pdf.despical.dev/security">How it works</a> ·
  <a href="https://pdf.despical.dev/api/docs">API</a>
</p>

---

## Features

**Content disarm and reconstruction.** Every upload goes through the same pipeline before anyone can open it:

1. Size, page-count and magic-byte checks. Files over the limit are rejected without being read.
2. SHA-256 fingerprint, checked against the admin blocklist.
3. ClamAV scan.
4. A PDFBox pass that removes JavaScript, open actions, launch actions, embedded files and executables,
   form submissions, XFA, rich media, dangerous URIs, and data hidden before or after the document.
5. The cleaned document is written out from scratch. Only this copy is ever served.

Each document gets a threat report with a risk score (clean, low, suspicious, dangerous) that lists every finding.

**Viewer.** PDF.js with scripting turned off and a strict nonce-based CSP. It has thumbnails, search, zoom, rotation,
dark-mode page inversion and keyboard shortcuts. Selecting text opens a floating menu with these actions: copy,
highlight in five colors, underline, strike-through, find in document, search the web, copy a link to the quote,
and count words. Highlights only live on screen and are never written into the file. Before a link inside the PDF
opens, a warning shows where it really leads.

**Sharing.** Each document gets a share link and a QR code, plus an optional password and an optional one-time link.
You choose how long it is kept (1 to 30 days), and a private delete link lets you remove it early.

**Metadata.** You can view a document's metadata, edit it and download the result, or download a copy with all metadata
stripped. The shared copy never changes.

**Retention.** When a document expires, its file is deleted from disk. The database row stays, so a link ID is never
reused and an old link can never point to someone else's file.

**Admin panel.** There can be several admins, each with Argon2 passwords and TOTP two-factor authentication. Repeated
failed logins lock the account. The panel has:

- A live dashboard: uploads, risk levels, processing times, disk usage and JVM health.
- A document browser with search and filters.
- Abuse reports from visitors.
- A hash blocklist.
- Runtime settings that apply without a restart.
- An audit log.

**Internals:**

- **Stack:** Java 25 with virtual threads, Spring Boot 4, PostgreSQL with Flyway, and Redis.
- **Uploads:** made idempotent with an `Idempotency-Key` header.
- **Rate limiting:** Bucket4j and nginx.
- **Errors:** RFC 9457 problem details.
- **API docs:** OpenAPI.
- **Metrics:** Prometheus, with a ready-made Grafana dashboard.
- **Languages:** English and Turkish, with light and dark themes.

## Running locally

You need JDK 25 and Node 22. You do not need Docker: the dev runner starts an embedded PostgreSQL and an
in-memory Redis.

```bash
./gradlew bootTestRun
```

Open http://localhost:8080. The admin panel is at http://localhost:8080/admin. Sign in with `admin` /
`change-me-please-now`. These are development credentials, created by `TestSecurePDFApplication`.

When you are only changing Java code, `-PskipFrontend` skips the Vite build. To rebuild the frontend on every change,
run `npm run watch` in `frontend/`.

## Tests

```bash
./gradlew test
```

JUnit covers the sanitizer, TOTP and Base32. Cucumber scenarios in `src/test/resources/features` exercise the whole
application against embedded PostgreSQL and Redis:

- A clean upload.
- A malicious upload.
- Rejection of a non-PDF file and of an oversized file.
- Idempotent retries.
- Retention: the ID is kept and the file is purged.
- Admin lockout.

## Deployment

The production stack runs with Docker Compose and has these services: `app`, `postgres`, `redis`, `clamav`, `nginx`,
plus `prometheus` and `grafana` under the optional `monitoring` profile. The bundled nginx listens on
`127.0.0.1:8090` and serves files through `X-Accel-Redirect`. TLS is handled by the host's reverse proxy.

```bash
git clone https://github.com/Despical/SecurePDF.git /opt/securepdf
cd /opt/securepdf
cp .env.example .env # fill in the secrets: openssl rand -base64 48
docker compose up -d --build
docker compose --profile monitoring up -d # optional
```

Example host nginx site, using certbot for the certificate:

```nginx
server {
    listen 443 ssl;
    http2 on;
    server_name pdf.despical.dev;

    ssl_certificate     /etc/letsencrypt/live/pdf.despical.dev/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/pdf.despical.dev/privkey.pem;

    client_max_body_size 101m;

    location / {
        proxy_pass http://127.0.0.1:8090;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto https;
        proxy_request_buffering off;
        proxy_read_timeout 150s;
    }
}
```

ClamAV needs about 1.5 GB of RAM. On a small server, set `SECUREPDF_CLAMAV_ENABLED=false`. All options are
documented in [`.env.example`](.env.example).

## API

```bash
curl -H "Idempotency-Key: $(uuidgen)" -F file=@report.pdf https://pdf.despical.dev/api/v1/documents
```

The response holds the share link, the delete token and the risk summary. The full reference is at
[`/api/docs`](https://pdf.despical.dev/api/docs).

## License

[GPL-3.0](LICENSE) © Berke Akçen
