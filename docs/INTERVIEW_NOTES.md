# AEM Multi-Tier SCADA Portal — Architecture & Interview Notes

## 1. Architecture Trade-Offs

- **Author / Publish Split (`sling-author:8080` vs. `sling-publish:8081`)**
  - *Why split?* Isolates authenticated write/dispatch workloads and OSGi administration from high-read public traffic. A spike in public dashboard readers never competes with operator dispatch writes, and public exposure of authoring UIs is eliminated.
  - *Run-mode awareness (`ScadaRunModeModel`):* Keeping a single OSGi artifact (`scada-osgi-bundle-1.0.0.jar`) deployed identically to Author and Publish mirrors real AEM Cloud Manager deployments where behavior adapts via run modes (`author` vs. `publish`) rather than divergent builds.
- **Explicit Push Replication (`POST /bin/scada/replicate`) vs. Automatic JCR Eventing**
  - *Trade-off:* Explicit activation via a dedicated Sling Servlet gives deterministic control over when draft/author changes go live (matching AEM's Replication Agent / Sling Content Distribution model), avoids infinite replication loops, and returns structured status (`publishStatus`, `cacheInvalidated`, `dispatcherStatus`) directly to callers (`incident.html`, `scada_sim.py --replicate`, `scripts/replicate.py`).
  - *Production evolution:* At enterprise scale, replace synchronous HTTP pushes with asynchronous durable queues (Sling Content Distribution / AEMaaCS Kafka-backed distribution) with retry/dead-letter queues and multi-publish fan-out.
- **Apache `httpd:2.4` + `mod_cache_disk` vs. Native Adobe `mod_dispatcher`**
  - *Trade-off:* Adobe's proprietary `mod_dispatcher` binary requires a licensed AEM SDK; configuring Apache `httpd:2.4` with `mod_rewrite` (deny-first filters), `mod_cache_disk` (`X-Cache` / `Age`), and an internal CGI invalidation endpoint (`/dispatcher/invalidate.cache` honoring `CQ-Action` and `CQ-Handle`) reproduces the exact security posture, caching lifecycle, and flush mechanics using 100% open-source Apache components.

## 2. Security Design

- **Deny-First Dispatcher Filters (`dispatcher/dispatcher.conf`)**
  - Explicitly denies `/system/*`, `/crx/*`, `/bin/*`, `/apps/*`, `/libs/*`, `/etc/*`, `/var/*`, `/conf/*`, `/oak:index/*`, `.infinity.json`, and sensitive selectors (`.tidy.json`, `.query.json`, `.feed.json`), then enforces `GET`/`HEAD`-only on `/content/scada/*`, explicitly allows only `/content/scada/[A-Za-z0-9/_-]+\.(html|model\.json|1\.json)`, and falls through to a **default deny (`403 Forbidden`)** rule.
  - Restricting dots in the path segment prevents selector-smuggling and path-traversal bypasses (e.g., `/content/scada/incidents.infinity.json/bypass.html`).
  - `CacheQuickHandler off` guarantees security `RewriteRule` checks execute **before** cache lookup on every request.
- **Replication Servlet Guardrails (`ScadaReplicationServlet.java`)**
  - Rejects any request when `SCADA_RUN_MODE=publish` (`403 Forbidden`), rejects anonymous/unauthenticated callers (`401 Unauthorized`), and strictly validates `path` against `^/content/scada/incidents/[A-Za-z0-9_-]+$` (`400 Bad Request`).
- **Secrets & Network Isolation in Production**
  - Local Docker Compose uses env vars (`SCADA_PUBLISH_USER` / `SCADA_PUBLISH_PASSWORD`) for reproducibility. In production GCP / Cloud deployments, store replication service-user credentials in **GCP Secret Manager** (or Vault), enforce mTLS + private VPC / network policies so only Author can reach Publish's replication endpoint and Dispatcher's `/dispatcher/invalidate.cache`, and never expose Publish directly to the public internet.

## 3. Caching & Invalidation

- `mod_cache_disk` stores cached `.header` and `.data` entries under `/var/cache/apache2/mod_cache_disk` (owned by `www-data`), emitting standard `X-Cache: MISS|HIT from dispatcher`, `X-Cache-Detail`, and `Age` headers.
- Whenever an incident is created or dispatched, `ScadaReplicationServlet` pushes the node to Publish first and **only after Publish returns 2xx** invokes `POST http://dispatcher:80/dispatcher/invalidate.cache` with `CQ-Action: Activate` and `CQ-Handle: <path>`. This prevents stale-cache re-population races.
- Invalidating the cache directory flushes both the individual incident (`.html` / `.model.json`) and parent listing views (`/content/scada/incidents.html` and `.1.json`), analogous to AEM Dispatcher's `statfileslevel` invalidation.

## 4. Failure Handling

- **Publish unreachable / non-2xx during replication:** `ScadaReplicationServlet` returns `502 Bad Gateway` with structured JSON error details and skips cache invalidation so Dispatcher continues serving last-known-good cached content.
- **Dispatcher flush unreachable:** Replication still succeeds on Publish (`replicated: true`) and reports `cacheInvalidated: false` + `dispatcherError` so operators/alerting can retry or rely on `CacheDefaultExpire` (300s TTL) for eventual consistency.
- **Author standalone compatibility:** `incident.html` gracefully ignores replication network errors if run against a standalone single-instance Sling container, keeping existing standalone workflows and tests working.
- **Healthchecks & startup ordering:** `docker-compose.yml` gates `dispatcher` and `sling-bootstrap` on `service_healthy` checks verifying both `/system/console/bundles.json` and `/content.json` return HTTP 200 so provisioning never races JCR startup.
