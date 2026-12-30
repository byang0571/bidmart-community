# Changelog

## 0.1.0-community — 2026-12-30

- Initial clean Community Edition derived from the private BidMart codebase.
- Removed production hosts, credentials, customer data, internal QA evidence and signing material.
- Added MIT License, security/contribution docs, third-party notices and clean administrator bootstrap.
- Added Dockerfile, docker-compose.yml, .dockerignore and container healthcheck; CI builds the image.
- Web/PDF branding neutralized for self-hosting; no production APK link or update server is bundled.
- Android applicationId and version isolated from the private production app; API base is configurable.
