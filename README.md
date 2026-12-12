# AI-Assisted SCADA Incident & SOP Portal (10-Layer Multi-Tier AEM / Apache Sling Architecture)
<img width="1644" height="929" alt="image" src="https://github.com/user-attachments/assets/a3bf3c8b-620c-491b-b190-b8714a581d08" />

An open-source **AI-Assisted SCADA Incident & Standard Operating Procedure (SOP) Portal** built across the full **10-Layer Multi-Tier AEM / Apache Sling Architecture**, running as a **production-style multi-tier Docker Compose topology (Author -> Publish -> Apache Dispatcher)**.

A Python SCADA simulator generates realistic industrial telemetry alerts paired with 3-step AI-recommended SOPs and publishes them into the **Sling Author (`:8080`)** JCR repository (Apache Jackrabbit Oak) via the **Sling POST Servlet**. Operators drive the full incident workflow lifecycle (**`OPEN -> DISPATCHED -> RESOLVED`**) and upload field inspection media to **AEM-style DAM (`/content/dam/scada/<assetId>/`)** as `nt:file` nodes on Author. An OSGi `ResourceChangeListener` (**`ScadaWorkflowAuditListener`**, backed by a JCR `rep:SystemUser` + `ServiceUserMapper`) automatically records immutable timestamped audit nodes under `<incident>/workflowHistory/*`, and the custom OSGi **Replication Servlet (`POST /bin/scada/replicate`)** pushes the updated incident and `workflowHistory/*` subtree to the read-only **Sling Publish (`:8081`)** tier and fires an AEM-style **Dispatcher cache-invalidation hook (`POST /dispatcher/invalidate.cache`)** on **Apache HTTP Server (`httpd:2.4` on `:8088`)**. The Dispatcher enforces deny-first security filters (blocking `/system/console`, `/crx`, `.infinity.json`, and writes) while caching allowed `.html`, `.model.json`, `.1.json`, and `/content/dam/scada/*` responses on disk via `mod_cache_disk` with `X-Cache` / `Age` headers. Valid **AEM Reference FileVault XMLs** (`aem-reference/`) document Touch UI dialogs, Editable Templates, Content Policies, and a Core Components Teaser v2 proxy alongside the live Sling runtime and automated **GitHub Actions CI/CD** (`.github/workflows/ci.yml`).

## 10-Layer Multi-Tier AEM / Apache Sling Architecture

```mermaid
flowchart LR
    SIM["Layer 4: Python SCADA Simulator<br/>(simulator/scada_sim.py)"]
    OPS["Authenticated Operator<br/>(Layer 8 Workflow &amp; Layer 9 DAM Upload)"]

    subgraph AUTHOR_TIER ["Layer 6: Author Tier (:8080 · SCADA_RUN_MODE=author)"]
        AUTH_JCR[("Layer 1 &amp; 9: Sling Author + JCR Oak &amp; DAM<br/>/content/scada/incidents/*<br/>&lt;incident&gt;/workflowHistory/*<br/>/content/dam/scada/&lt;assetId&gt;/*")]
        AUTH_OSGI["Layers 2, 6 &amp; 8: OSGi Bundle<br/>ScadaIncidentModel + ScadaRunModeModel<br/>ScadaWorkflowAuditListener (SystemUser)<br/>POST /bin/scada/replicate"]
        AUTH_HTL["Layer 3: HTL Templates (Editable)<br/>incident.html + dashboard.html"]
    end

    subgraph PUBLISH_TIER ["Layer 6: Publish Tier (:8081 · SCADA_RUN_MODE=publish)"]
        PUB_JCR[("Layer 1 &amp; 9: Sling Publish (Read-Only)<br/>/content/scada/incidents/*<br/>&lt;incident&gt;/workflowHistory/*<br/>/content/dam/scada/&lt;assetId&gt;/*")]
        PUB_HTL["Layer 3 &amp; 4: HTL Views (Read-Only) +<br/>Headless JSON (.model.json / .1.json)"]
    end

    subgraph DISPATCHER_TIER ["Layer 7: Apache Dispatcher Tier (:8088 · httpd:2.4)"]
        FILTER["Deny-First Security Filters<br/>403: /system/console, /crx, .infinity.json, POSTs<br/>Allow: /content/scada/*.html|.model.json &amp; /content/dam/scada/*"]
        CACHE["mod_cache / mod_cache_disk<br/>X-Cache (HIT/MISS) &amp; Age Headers<br/>POST /dispatcher/invalidate.cache"]
    end

    PUBLIC["Public Consumers &amp; Layer 5: EDS Status Page<br/>(eds-status-page/ Vanilla JS/CSS)"]
    CI["Layer 10: AEM Reference Module &amp; GitHub Actions CI/CD<br/>aem-reference/ + .github/workflows/ci.yml"]

    SIM -->|"HTTP POST (SlingPostServlet)"| AUTH_JCR
    OPS -->|"OPEN -&gt; DISPATCHED -&gt; RESOLVED + DAM Upload"| AUTH_HTL
    AUTH_JCR --> AUTH_HTL
    AUTH_JCR <-->|"Oak ResourceChangeListener (workflowHistory/*)"| AUTH_OSGI
    AUTH_OSGI -->|"1. Replicate Incident + workflowHistory (HTTP POST)"| PUB_JCR
    AUTH_OSGI -->|"2. CQ-Action: Activate (Cache Flush)"| CACHE
    PUB_JCR --> PUB_HTL
    PUBLIC -->|"GET /content/scada/* &amp; /content/dam/scada/*"| FILTER
    FILTER --> CACHE
    CACHE -->|"Cache MISS Proxy"| PUB_HTL
    CI -.->|"Reference XMLs + OSGi (21) &amp; Simulator (5) Tests"| AUTH_OSGI
```

## AEM Competency Coverage

| AEM Competency | Implementation in This Project | Key Paths / Components | Verification Status |
| :--- | :--- | :--- | :--- |
| **Author / Publish Architecture & Replication (Layer 6)** | Run-mode-aware Sling Author (`:8080`, editable) & Sling Publish (`:8081`, read-only) with custom OSGi push replication (`POST /bin/scada/replicate`) syncing incidents + `workflowHistory/*`. | [`docker-compose.yml`](docker-compose.yml), [`ScadaRunModeModel.java`](scada-osgi-bundle/src/main/java/com/scada/models/ScadaRunModeModel.java), [`ScadaReplicationServlet.java`](scada-osgi-bundle/src/main/java/com/scada/servlets/ScadaReplicationServlet.java) | Verified live + JUnit 5 (7 servlet + 3 run-mode tests) |
| **Apache Dispatcher — Security, Caching & Flush (Layer 7)** | Apache `httpd:2.4` (`:8088`) enforcing deny-first filters (403 on `/system/*`, `/crx/*`, `/bin/*`, `.infinity.json`, and write methods), `mod_cache_disk` (`X-Cache`, `Age`), and CGI cache invalidation (`CQ-Action: Activate`). | [`dispatcher/dispatcher.conf`](dispatcher/dispatcher.conf), [`dispatcher/invalidate-cache.sh`](dispatcher/invalidate-cache.sh), [`dispatcher/Dockerfile`](dispatcher/Dockerfile) | Verified live (`403` filter suite + `MISS -> HIT` + invalidation) |
| **Workflows & Event-Driven Audit Trail (Layer 8)** | Multi-step incident lifecycle (`OPEN -> DISPATCHED -> RESOLVED`) observed by OSGi `ResourceChangeListener` (`ScadaWorkflowAuditListener`) using a provisioned JCR `rep:SystemUser` + `ServiceUserMapper` to write `<incident>/workflowHistory/*` nodes. | [`ScadaWorkflowAuditListener.java`](scada-osgi-bundle/src/main/java/com/scada/listeners/ScadaWorkflowAuditListener.java), [`WorkflowAuditEntry.java`](scada-osgi-bundle/src/main/java/com/scada/models/WorkflowAuditEntry.java), [`scripts/bootstrap.sh`](scripts/bootstrap.sh) | Verified live (`OPEN -> DISPATCHED -> RESOLVED` replicated to Publish/Dispatcher) + JUnit 5 (4 listener tests) |
| **AEM Assets / DAM (Layer 9)** | Asset-scoped DAM folder hierarchy (`/content/dam/scada/<assetId>/`) storing uploaded inspection images/PDFs as JCR `nt:file` + `jcr:content` (`nt:resource` with `jcr:mimeType`), exposed via `ScadaIncidentModel.getDamAssets()`, HTL gallery, and cached Dispatcher delivery. | [`DamAssetItem.java`](scada-osgi-bundle/src/main/java/com/scada/models/DamAssetItem.java), [`ScadaIncidentModel.java`](scada-osgi-bundle/src/main/java/com/scada/models/ScadaIncidentModel.java), [`sling-htl/incident.html`](sling-htl/incident.html) | Verified live (`nt:file` JCR check, Author & Dispatcher page/binary visibility) + JUnit 5 |
| **AEM Reference Module & CI/CD (Layer 10)** | Valid AEM / AEMaaCS FileVault JCR XML definitions for Touch UI CoralUI 3 `_cq_dialog`, Editable Template (`structure`, `initial`, `policies`), Content Policies, and a Core Components Teaser v2 proxy (`sling:resourceSuperType`), paired with GitHub Actions CI (`ci.yml`). | [`aem-reference/README.md`](aem-reference/README.md), [`aem-reference/apps/scada/`](aem-reference/apps/scada/), [`aem-reference/conf/scada/`](aem-reference/conf/scada/), [`.github/workflows/ci.yml`](.github/workflows/ci.yml) | Validated FileVault XML structure mapped 1:1 to `ScadaIncidentModel` + 21 Maven JUnit 5 & 5 pytest tests |
| **Sling / JCR, OSGi, HTL, Headless JSON & EDS (Layers 1–5)** | Apache Jackrabbit Oak JCR persistence, Apache Felix OSGi + Sling Models, HTL (`incident.html` / `dashboard.html`), Sling Models Jackson Exporter (`.model.json`), and zero-framework EDS status page (`eds-status-page/`). | [`scada-osgi-bundle/`](scada-osgi-bundle/), [`sling-htl/`](sling-htl/), [`simulator/`](simulator/), [`eds-status-page/`](eds-status-page/) | Verified live + 21 Maven JUnit 5 + 5 pytest tests |

## 10-Layer Multi-Tier AEM / Apache Sling Technology Stack Mapping

| Layer | Project Component | Path | AEM / Open-Source Technology | Role in Portal |
| :--- | :--- | :--- | :--- | :--- |
| **Layer 1: Sling + JCR** | **JCR Node Tree & Sling POST Servlet** | `/content/scada/incidents/*`, [`scripts/bootstrap.sh`](scripts/bootstrap.sh) | **Apache Sling** + **JCR (Apache Jackrabbit Oak)** | Persists the incidents folder (`sling:OrderedFolder`) and each SCADA incident as an `nt:unstructured` node (`assetId`, `severity`, `alertMessage`, `aiSop`, `status`) with resource-first REST routing and direct POST mutations. |
| **Layer 2: OSGi + Sling Models** | **OSGi Bundle & Sling Models** | [`scada-osgi-bundle/`](scada-osgi-bundle/) | **Apache Felix (OSGi)** + **Sling Models** (`bnd-maven-plugin`) | Packages `ScadaIncidentModel` and `ScadaRunModeModel` as an OSGi bundle, adapts JCR `Resource` nodes, computes `priorityLevel`, `escalated`, `damAssets`, and `workflowHistory`, and detects Author vs. Publish run mode. |
| **Layer 3: HTL Templates** | **HTL Incident & Dashboard Views** | [`sling-htl/incident.html`](sling-htl/incident.html), [`sling-htl/dashboard.html`](sling-htl/dashboard.html) | **HTL (Sightly)** Server-Side Templates | Maps `sling:resourceType` to XSS-safe server-side HTML views: `incident.html` binds `ScadaIncidentModel` & `ScadaRunModeModel` via `data-sly-use`, and `dashboard.html` lists child incidents (`data-sly-list`) with live severity filtering. |
| **Layer 4: Headless JSON** | **Jackson Exporter & SCADA Simulator** | [`ScadaIncidentModel.java`](scada-osgi-bundle/src/main/java/com/scada/models/ScadaIncidentModel.java), [`simulator/scada_sim.py`](simulator/scada_sim.py) | **Sling Models Jackson Exporter** (`@Exporter`) + **Python (`requests`)** | Exposes enriched model JSON at `<incident>.model.json` and folder telemetry at `/content/scada/incidents.1.json`; simulates `PUMP-02`, `TURB-01`, and `VALVE-07` alerts with 3-step AI SOPs. |
| **Layer 5: EDS Status Page** | **EDS Plant Status Page** | [`eds-status-page/`](eds-status-page/) | **Adobe Edge Delivery Services (EDS)** (Zero-Framework Vanilla JS/CSS) | Semantic `index.html` + `scripts/aem-eds.js` runtime + self-contained `blocks/scada-status/` block fetching `/content/scada/incidents.1.json` with automatic offline/GitHub Pages snapshot fallback. |
| **Layer 6: Author/Publish + Replication** | **Multi-Tier Run Modes & Replication Servlet** | [`docker-compose.yml`](docker-compose.yml), [`ScadaReplicationServlet.java`](scada-osgi-bundle/src/main/java/com/scada/servlets/ScadaReplicationServlet.java), [`scripts/replicate.py`](scripts/replicate.py) | **Sling Author (`:8080`) / Publish (`:8081`)** + **OSGi Servlet (`POST /bin/scada/replicate`)** | Separates authenticated authoring (`SCADA_RUN_MODE=author`) from read-only public delivery (`SCADA_RUN_MODE=publish`) and pushes updated incidents + `workflowHistory/*` subtrees with Dispatcher flush triggers. |
| **Layer 7: Apache Dispatcher** | **Reverse Proxy, Security Filter & Disk Cache** | [`dispatcher/dispatcher.conf`](dispatcher/dispatcher.conf), [`dispatcher/invalidate-cache.sh`](dispatcher/invalidate-cache.sh), [`dispatcher/Dockerfile`](dispatcher/Dockerfile) | **Apache HTTP Server (`httpd:2.4` on `:8088`)** + **`mod_cache_disk`** | Enforces deny-first security filters (blocking `/system/console`, `/crx`, `.infinity.json`, and write methods), caches allowed `.html`, `.model.json`, `.1.json`, and DAM assets with `X-Cache`/`Age`, and handles `POST /dispatcher/invalidate.cache`. |
| **Layer 8: Workflows + Audit Listener** | **Lifecycle Transitions & Audit Trail** | [`ScadaWorkflowAuditListener.java`](scada-osgi-bundle/src/main/java/com/scada/listeners/ScadaWorkflowAuditListener.java), [`WorkflowAuditEntry.java`](scada-osgi-bundle/src/main/java/com/scada/models/WorkflowAuditEntry.java) | **Oak `ResourceChangeListener`** + **JCR `rep:SystemUser` / `ServiceUserMapper`** | Observes incident status transitions (`OPEN -> DISPATCHED -> RESOLVED`) and automatically writes immutable, timestamped audit nodes under `<incident>/workflowHistory/*`. |
| **Layer 9: DAM (`/content/dam/scada`)** | **Asset-Scoped Media Repository & Gallery** | `/content/dam/scada/<assetId>/*`, [`DamAssetItem.java`](scada-osgi-bundle/src/main/java/com/scada/models/DamAssetItem.java) | **AEM Assets / JCR `nt:file` + `nt:resource` (`jcr:mimeType`)** | Stores field inspection images and PDFs per asset ID in `/content/dam/scada/<assetId>/`, surfaces them via `ScadaIncidentModel.getDamAssets()` and the HTL gallery, and serves cached binaries through Dispatcher. |
| **Layer 10: AEM Reference Module + GitHub Actions CI/CD** | **FileVault Authoring Contracts & Automated Pipeline** | [`aem-reference/`](aem-reference/), [`.github/workflows/ci.yml`](.github/workflows/ci.yml) | **AEM / AEMaaCS FileVault JCR XMLs** + **GitHub Actions** (Java 21 Maven + Python 3.11 pytest) | Documents Touch UI CoralUI 3 `_cq_dialog`, Editable Templates, Content Policies, and a Core Components Teaser v2 proxy (`sling:resourceSuperType`), while CI runs `mvn -B clean package` (21 JUnit 5 tests) and `pytest -v` (5 tests) on every push/PR. |

## 10-Layer AEM / Apache Sling vs. Enterprise Stack Analogy Table

For engineers coming from **.NET / Azure** or **Spring Boot / Modern Web** ecosystems—or anyone looking for a plain-English mental model—this table maps all **10 layers** of the multi-tier AEM / Apache Sling SCADA portal to their enterprise equivalents and a soccer match analogy:

| Layer | AEM / Apache Sling (This Project) | Core Responsibility | .NET / Azure Equivalent | Spring Boot / Modern Web Equivalent | Layman Analogy (Soccer Match) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Layer 1: Sling + JCR** | **Apache Sling + JCR (Jackrabbit Oak) & Sling POST Servlet** | Resource-first REST routing, direct resource mutations without controller boilerplate, and hierarchical content store (`/content/scada/incidents/*`) | ASP.NET Core + `[HttpPost]` EF Core + Azure Cosmos DB | Spring Web + `@PostMapping` Spring Data + MongoDB (Document Store) | **Official Match Sheet** — authoritative record of lineups, scores, and live touchline substitutions |
| **Layer 2: OSGi + Sling Models** | **Java OSGi Bundle (Apache Felix) + Sling Models** | Modular runtime services & resource-to-ViewModel adaptation (`ScadaIncidentModel`, `ScadaRunModeModel`) | .NET DI Services + ViewModels | Spring Beans (`@Service`) + ViewModels / DTOs | **Referee & VAR Booth** — applies the rules, reviews incidents, and calculates official calls |
| **Layer 3: HTL Templates** | **HTL (Sightly) Templates (`incident.html`, `dashboard.html`)** | Context-aware, XSS-safe server-side HTML rendering | ASP.NET Core Razor Pages | Thymeleaf Templates | **Stadium Scoreboard** — displays formatted live match details directly for the in-stadium crowd |
| **Layer 4: Headless JSON** | **Sling Model Jackson Exporter (`.model.json` / `.1.json`) + SCADA Simulator** | Built-in headless JSON API exposing enriched incident data and telemetry feeds | ASP.NET Core Web API (`[ApiController]`) | Spring `@RestController` + Jackson | **Live Broadcast Stats Feed** — structured live data stream delivered to broadcasters and apps |
| **Layer 5: EDS Status Page** | **EDS-Style Vanilla JS Status Page (`eds-status-page/`)** | Zero-framework, edge-ready frontend consuming `/content/scada/incidents.1.json` with offline fallback | Azure Static Web App | React / Vanilla SPA (CDN / Edge-hosted) | **Lightweight Fan Ticker** — fast, bare-bones live score ticker for fans checking in anywhere |
| **Layer 6: Author/Publish + Replication** | **Sling Author (`:8080`) + `POST /bin/scada/replicate` -> Sling Publish (`:8081`)** | Decoupled authenticated authoring vs. read-only public runtime (`SCADA_RUN_MODE`) with push replication | Staging/Admin CMS + Publishing Pipeline -> Read-Only Web App | Admin Service + Event/Sync Worker -> Public Read Replica | **Locker Room vs. Pitch** — coaches prepare tactics privately in the locker room before taking the official lineup onto the pitch for spectators |
| **Layer 7: Apache Dispatcher** | **Apache Dispatcher (`httpd:2.4` on `:8088`)** | Reverse proxy with deny-first security filters (`/system/console`, `/crx`, `.infinity.json`, writes blocked), `mod_cache_disk` (`X-Cache`/`Age`), & cache invalidation | Azure Front Door / WAF + Output Cache | Nginx / Varnish Reverse Proxy + WAF + Cache Purge | **Stadium Security & Turnstiles** — gatekeepers block restricted back-of-house tunnels while turnstiles move ticketed crowds through fast |
| **Layer 8: Workflows + Audit Listener** | **`OPEN -> DISPATCHED -> RESOLVED` + `ScadaWorkflowAuditListener` (`workflowHistory/*`)** | Event-driven lifecycle tracking via Oak `ResourceChangeListener` & JCR `rep:SystemUser` persisting immutable timestamped audit nodes | Azure Durable Functions / Event Grid Audit Log | Spring State Machine / `ApplicationEventListener` Audit Table | **Match Official Audit Log** — the fourth official records every kickoff, substitution, card, and final whistle with exact timestamps in the official book |
| **Layer 9: DAM (`/content/dam/scada`)** | **AEM Assets / DAM (`/content/dam/scada/<assetId>/`, `nt:file` + `DamAssetItem`)** | Binary inspection photos & PDFs stored in JCR (`nt:file` / `nt:resource`) and rendered on incident pages & cached via Dispatcher | Azure Blob Storage + Media Library | S3 / MinIO Object Store + Asset Metadata Service | **Team Media & Tape Room** — organized archive of match footage, tactical photos, and scouting reports linked directly to each game |
| **Layer 10: AEM Reference Module + GitHub Actions CI/CD** | **Touch UI `_cq_dialog`, Editable Templates, Content Policies & Core Teaser v2 Proxy (`aem-reference/`) + GitHub Actions (`.github/workflows/ci.yml`)** | Standardized FileVault JCR XML authoring contracts, locked template structure, component inheritance, & automated Maven/pytest build-and-test pipeline | Sitecore/Optimizely Content Types + Azure DevOps Pipelines | CMS Schema / Page Builder Blueprints + GitHub Actions (Maven / pytest) | **Tactical Playbook & Pre-Match Drills** — standardized pitch markings and play blueprints verified in routine pre-match scrimmages before kickoff |

## Repository Structure

```text
aem-scada-project/
├── .github/
│   └── workflows/
│       └── ci.yml                       # Layer 10: GitHub Actions CI/CD (OSGi Maven + Python pytest)
├── aem-reference/                       # Layer 10: Valid AEM / AEMaaCS FileVault JCR XML reference definitions
│   ├── README.md                        # Mapping of Touch UI dialogs, Editable Templates & Core Proxy
│   ├── apps/scada/components/
│   │   ├── incident/                    # Component definition & CoralUI 3 _cq_dialog/.content.xml
│   │   └── alert-teaser/                # Core Components Teaser v2 proxy (sling:resourceSuperType)
│   └── conf/scada/settings/wcm/
│       ├── policies/.content.xml        # AEM Content Policies (allowed components & DAM root)
│       └── templates/scada-incident-page/  # Editable Template (structure, initial, policies)
├── dispatcher/                          # Layer 7: Apache Dispatcher tier (httpd:2.4 on :8088)
│   ├── Dockerfile                       # httpd:2.4 image with mod_cache_disk & CGI invalidation
│   ├── dispatcher.conf                  # Deny-first security filters, mod_cache_disk, reverse proxy
│   ├── invalidate-cache.sh              # POST /dispatcher/invalidate.cache flush hook
│   └── healthz                          # Health check response
├── docs/
│   ├── INTERVIEW_NOTES.md               # Architecture trade-offs, security, caching & failure handling
│   └── evidence/                        # Captured Maven, pytest, live E2E, and teardown logs
├── eds-status-page/                     # Layer 5: Adobe EDS-style zero-framework status frontend
│   ├── index.html                       # Semantic HTML shell with authored scada-status block config
│   ├── scripts/
│   │   └── aem-eds.js                   # Lightweight EDS section/block decorator & loader
│   ├── styles/
│   │   └── styles.css                   # Global design tokens & progressive reveal styles
│   ├── data/
│   │   └── incidents-snapshot.json      # Offline / GitHub Pages fallback in Sling .1.json format
│   └── blocks/
│       └── scada-status/
│           ├── scada-status.js          # Vanilla JS block (Plant Status banner + filterable list)
│           └── scada-status.css         # Scoped block stylesheet
├── scada-osgi-bundle/                   # Layers 2, 4, 6, 8 & 9: Maven Java 17 OSGi bundle, Sling Models, Audit Listener, DAM DTO, Replication Servlet & JUnit 5 tests
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/scada/
│       │   ├── listeners/ScadaWorkflowAuditListener.java   # Layer 8: Oak ResourceChangeListener writing workflowHistory/*
│       │   ├── models/DamAssetItem.java                    # Layer 9: DAM nt:file DTO (/content/dam/scada/<assetId>/)
│       │   ├── models/ScadaIncidentModel.java              # Layers 2 & 4: Sling Model + Jackson Exporter (.model.json)
│       │   ├── models/ScadaRunModeModel.java               # Layers 2 & 6: Run-mode detection (author vs. publish)
│       │   ├── models/WorkflowAuditEntry.java              # Layer 8: Workflow audit trail DTO
│       │   └── servlets/ScadaReplicationServlet.java       # Layer 6: POST /bin/scada/replicate (incident + workflowHistory)
│       └── test/java/com/scada/
│           ├── listeners/ScadaWorkflowAuditListenerTest.java
│           ├── models/ScadaIncidentModelTest.java
│           ├── models/ScadaRunModeModelTest.java
│           └── servlets/ScadaReplicationServletTest.java
├── scripts/
│   ├── bootstrap.sh                     # Layers 1, 6 & 8: Provisions JCR tree, SystemUser, HTL templates & OSGi bundle on Author & Publish
│   └── replicate.py                     # Layer 6: Lightweight CLI helper calling POST /bin/scada/replicate
├── simulator/                           # Layer 4: Python SCADA alert generator & pytest unit tests
│   ├── scada_sim.py                     # Supports --replicate to auto-push to Publish + flush Dispatcher
│   └── test_scada_sim.py
├── sling-htl/                           # Layer 3: HTL (Sightly) component templates
│   ├── incident.html                    # Single incident card (run-mode aware: Author dispatch vs Publish read-only)
│   └── dashboard.html                   # Multi-incident dashboard with severity filtering
├── docker-compose.yml                   # Layers 6 & 7: Multi-tier Author (:8080) + Publish (:8081) + Dispatcher (:8088) stack
├── .gitignore
└── README.md
```

## Quick Start (10-Layer Multi-Tier Author + Publish + Dispatcher)

### Prerequisites

- **Docker & Docker Compose v2** (`docker compose`)
- **Java 17+** (or Java 21, as used in CI) and **Maven 3.8+** (to build the OSGi bundle)
- **Python 3.10+** with `requests` and `pytest` (`pip install requests pytest`)

### 1. Build the OSGi Bundle (Layers 2, 4, 6, 8 & 9)

```bash
mvn -B -f scada-osgi-bundle/pom.xml clean package
```

This runs all 21 JUnit 5 tests (`ScadaIncidentModelTest`, `ScadaRunModeModelTest`, `ScadaReplicationServletTest`, `ScadaWorkflowAuditListenerTest`) and produces `scada-osgi-bundle/target/scada-osgi-bundle-1.0.0.jar`.

### 2. Start the Multi-Tier Stack with Docker Compose (Layers 1, 3, 6 & 7)

```bash
docker compose up -d --build
```

This starts all tiers automatically:
- **`sling-author`** (`http://localhost:8080`, `SCADA_RUN_MODE=author`): Authenticated authoring, dispatch, and replication (`POST /bin/scada/replicate`).
- **`sling-publish`** (`http://localhost:8081`, `SCADA_RUN_MODE=publish`): Read-only public Sling instance.
- **`dispatcher`** (`http://localhost:8088`, `httpd:2.4`): Deny-first security filters, `mod_cache_disk` response caching (`X-Cache` / `Age`), and cache-invalidation hook (`POST /dispatcher/invalidate.cache`).
- **`sling-bootstrap`**: One-shot init container that runs [`scripts/bootstrap.sh`](scripts/bootstrap.sh) once Author and Publish are healthy, uploading HTL templates, creating `/content/scada/incidents`, and installing `scada-osgi-bundle-1.0.0.jar` on both instances.

### 3. Generate & Replicate a SCADA Incident (Layers 4, 6, 8 & 9)

```bash
python3 simulator/scada_sim.py --replicate
```

Or replicate any existing incident node manually via `POST /bin/scada/replicate` (or `python3 scripts/replicate.py /content/scada/incidents/inc-001`):

```bash
curl -s -u admin:admin \
  -d "path=/content/scada/incidents/inc-001" \
  http://localhost:8080/bin/scada/replicate | python3 -m json.tool
```

Browse the tiers:
- **Author Dashboard (Editable / Dispatch):** `http://localhost:8080/content/scada/incidents.html`
- **Public Dashboard via Apache Dispatcher (Cached / Read-Only):** `http://localhost:8088/content/scada/incidents.html`
- **Public Headless Model JSON via Dispatcher (Cached):** `http://localhost:8088/content/scada/incidents/<id>.model.json`

### 4. Launch the EDS-Style Public Plant Status Page (Layer 5)

Serve `eds-status-page/` using any static HTTP server (zero build step, zero npm packages):

```bash
python3 -m http.server 3000 --directory eds-status-page
```

Open `http://localhost:3000` in your browser. The `blocks/scada-status/` EDS block attempts to fetch live incident data from `/content/scada/incidents.1.json` (served by Author `:8080` or cached via Dispatcher `:8088` with CORS enabled) and automatically falls back to `eds-status-page/data/incidents-snapshot.json` for offline or GitHub Pages viewing.

### 5. Run Unit Tests & CI Checks Locally (Layer 10)

The GitHub Actions workflow (`.github/workflows/ci.yml`) runs these two suites automatically on every push and pull request to `main`:

```bash
# Java OSGi Sling Models & Replication Servlet build + JUnit 5 tests
mvn -B -f scada-osgi-bundle/pom.xml clean package

# Python simulator & replication helper unit tests (pytest)
pytest -v simulator/
```

## Example `curl` Commands & Sample Responses

### Create an Incident Manually (Sling POST Servlet)

```bash
curl -u admin:admin \
  -F "jcr:primaryType=nt:unstructured" \
  -F "sling:resourceType=scada/components/incident" \
  -F "assetId=COMP-04" \
  -F "severity=CRITICAL" \
  -F "alertMessage=High Discharge Pressure (145 PSI)" \
  -F "aiSop=1. Verify suction valve position. 2. Check cooling water flow. 3. Initiate controlled bypass if pressure exceeds 150 PSI." \
  http://localhost:8080/content/scada/incidents/inc-001
```

### View Rendered HTL Dashboard & Incident Page (`.html`)

```bash
# Full incidents dashboard (dashboard.html)
curl -u admin:admin http://localhost:8080/content/scada/incidents.html

# Individual incident card (incident.html)
curl -u admin:admin http://localhost:8080/content/scada/incidents/inc-001.html
```

### Fetch All Incidents JSON for EDS Frontend (`.1.json`)

```bash
curl -s http://localhost:8080/content/scada/incidents.1.json | python3 -m json.tool
```

### Fetch Raw JCR Properties (`.json`)

```bash
curl -s -u admin:admin http://localhost:8080/content/scada/incidents/inc-001.json | python3 -m json.tool
```

Sample `.json` response:

```json
{
  "jcr:primaryType": "nt:unstructured",
  "alertMessage": "High Discharge Pressure (145 PSI)",
  "assetId": "COMP-04",
  "aiSop": "1. Verify suction valve position. 2. Check cooling water flow. 3. Initiate controlled bypass if pressure exceeds 150 PSI.",
  "sling:resourceType": "scada/components/incident",
  "severity": "CRITICAL"
}
```

### Fetch Enriched Sling Model Export (`.model.json`)

```bash
curl -s -u admin:admin http://localhost:8080/content/scada/incidents/inc-001.model.json | python3 -m json.tool
```

Sample `.model.json` response (includes computed `priorityLevel` and `escalated` fields from `ScadaIncidentModel`):

```json
{
  "assetId": "COMP-04",
  "severity": "CRITICAL",
  "alertMessage": "High Discharge Pressure (145 PSI)",
  "aiSop": "1. Verify suction valve position. 2. Check cooling water flow. 3. Initiate controlled bypass if pressure exceeds 150 PSI.",
  "escalated": true,
  "priorityLevel": "P1 - IMMEDIATE DISPATCH"
}
```

## Verification & Test Logs

All automated unit tests and live multi-tier Docker Compose checks were executed and captured in [`docs/evidence/`](docs/evidence/).

### 1. Java OSGi Unit Tests (`mvn -B clean package`)

Command:

```bash
mvn -B -f scada-osgi-bundle/pom.xml clean package
```

Verified output (**21 passed, 0 failed** — full log in [`docs/evidence/maven-tests.log`](docs/evidence/maven-tests.log)):

```text
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.scada.servlets.ScadaReplicationServletTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.471 s -- in com.scada.servlets.ScadaReplicationServletTest
[INFO] Running com.scada.listeners.ScadaWorkflowAuditListenerTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.210 s -- in com.scada.listeners.ScadaWorkflowAuditListenerTest
[INFO] Running com.scada.models.ScadaRunModeModelTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.035 s -- in com.scada.models.ScadaRunModeModelTest
[INFO] Running com.scada.models.ScadaIncidentModelTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.079 s -- in com.scada.models.ScadaIncidentModelTest
[INFO]
[INFO] Results:
[INFO]
[INFO] Tests run: 21, Failures: 0, Errors: 0, Skipped: 0
[INFO]
[INFO] --- maven-jar-plugin:3.3.0:jar (default-jar) @ scada-osgi-bundle ---
[INFO] Building jar: /home/db/aem-scada-project/scada-osgi-bundle/target/scada-osgi-bundle-1.0.0.jar
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
```

### 2. Python SCADA Simulator & Replication Tests (`pytest -v simulator/`)

Command:

```bash
pytest -v simulator/
```

Verified output (**5 passed, 0 failed** — full log in [`docs/evidence/pytest.log`](docs/evidence/pytest.log)):

```text
============================= test session starts ==============================
platform linux -- Python 3.12.3, pytest-9.2.0, pluggy-1.7.0 -- /home/db/venv/bin/python3
cachedir: .pytest_cache
rootdir: /home/db/aem-scada-project
collected 5 items

simulator/test_scada_sim.py::test_generate_mock_alert_structure PASSED   [ 20%]
simulator/test_scada_sim.py::test_build_sling_payload PASSED             [ 40%]
simulator/test_scada_sim.py::test_post_incident PASSED                   [ 60%]
simulator/test_scada_sim.py::test_replicate_incident PASSED              [ 80%]
simulator/test_scada_sim.py::test_post_incident_with_replication PASSED  [100%]

============================== 5 passed in 0.03s ===============================
```

### 3. Live Multi-Tier Verification (Author `:8080` -> Publish `:8081` -> Dispatcher `:8088`)

Full raw transcript saved in [`docs/evidence/multi-tier-e2e.log`](docs/evidence/multi-tier-e2e.log).

#### A. Apache Dispatcher Deny-First Security Filters (`:8088`)

```text
GET  http://localhost:8088/system/console -> HTTP 403
GET  http://localhost:8088/system/console/bundles.json -> HTTP 403
GET  http://localhost:8088/crx -> HTTP 403
GET  http://localhost:8088/crx/de/index.jsp -> HTTP 403
GET  http://localhost:8088/content/scada/incidents.infinity.json -> HTTP 403
GET  http://localhost:8088/bin/scada/replicate -> HTTP 403
GET  http://localhost:8088/apps/scada/components/dashboard/dashboard.html -> HTTP 403
GET  http://localhost:8088/unknown-path -> HTTP 403
POST http://localhost:8088/content/scada/incidents/inc-wf-e2e.html -> HTTP 403
POST http://localhost:8088/content/dam/scada/COMP-04 -> HTTP 403
```

#### B. Apache Dispatcher `mod_cache_disk` Caching (`X-Cache` & `Age`)

```text
--- Request 1: GET /content/scada/incidents.html ---
HTTP 200 | X-Cache: MISS from dispatcher | X-Cache-Detail: "cache miss: attempting entity save" from dispatcher | X-Dispatcher: AEM-SCADA-Dispatcher

--- Request 2 (2s later): GET /content/scada/incidents.html ---
HTTP 200 | Age: 6 | X-Cache: HIT from dispatcher | X-Cache-Detail: "cache hit" from dispatcher | X-Dispatcher: AEM-SCADA-Dispatcher
```

#### C. Full Workflow Lifecycle (`OPEN -> DISPATCHED -> RESOLVED`), Audit Trail & Replication

1. Confirmed `com.scada.listeners.ScadaWorkflowAuditListener` and `com.scada.servlets.ScadaReplicationServlet` are `active` in Author's OSGi console.
2. Created `inc-wf-e2e` (`assetId=COMP-04`, `status=OPEN`) on Author (`:8080`) -> `HTTP 201`; verified Publish (`:8081`) returned `HTTP 404` before replication, and `ScadaWorkflowAuditListener` wrote the `INCIDENT_OPENED` (`OPEN`) node under `workflowHistory/`.
3. Transitioned `OPEN -> DISPATCHED` (`dispatchedTo=Ops Team Alpha`) and `DISPATCHED -> RESOLVED` (`resolvedBy=Shift Lead Maria`) on Author (`:8080`), confirming all 3 immutable audit entries (`OPEN`, `DISPATCHED`, `RESOLVED`) were recorded chronologically under `/content/scada/incidents/inc-wf-e2e/workflowHistory/*`.
4. Triggered `POST http://localhost:8080/bin/scada/replicate` (`path=/content/scada/incidents/inc-wf-e2e`):
   ```json
   {
     "replicated": true,
     "path": "/content/scada/incidents/inc-wf-e2e",
     "publishUrl": "http://sling-publish:8080/content/scada/incidents/inc-wf-e2e",
     "publishStatus": 201,
     "status": "RESOLVED",
     "dispatchedTo": "Ops Team Alpha",
     "resolvedBy": "Shift Lead Maria",
     "workflowHistorySynced": 3,
     "cacheInvalidated": true,
     "dispatcherStatus": 200
   }
   ```
5. Verified Publish (`:8081`) persisted all 3 `workflowHistory/*` nodes directly and rejected `POST /bin/scada/replicate` with `HTTP 403`.
6. Verified Dispatcher (`:8088`) served fresh (`X-Cache: MISS` -> `HIT`, `Age: 3`) `.model.json` and read-only `.html` containing all 3 `workflowHistory` entries and `RESOLVED` state while omitting `#dispatch-form`, `#resolve-form`, and `#dam-upload-form`.

#### D. AEM DAM Upload (`/content/dam/scada/COMP-04/`) & Incident Page Visibility

1. Uploaded sample inspection image `comp04_thermal_scan.png` to Author `/content/dam/scada/COMP-04` (`HTTP 201`).
2. Verified JCR storage at `/content/dam/scada/COMP-04/comp04_thermal_scan.png.2.json`: `"jcr:primaryType": "nt:file"` with `jcr:content` (`"jcr:primaryType": "nt:resource"`, `"jcr:mimeType": "image/png"`, `":jcr:data": 70`).
3. Verified visibility on the incident page (`.html` gallery and `.model.json` `damAssets` array) on Author (`:8080`) and, after syncing the DAM asset to Publish, confirmed cached delivery (`X-Cache: MISS` -> `HIT`, `Age: 2`) and HTML visibility via Dispatcher (`:8088`).
4. Verified `python3 simulator/scada_sim.py --replicate` created a live incident and replicated it with `workflowHistorySynced: 1`, `cacheInvalidated: true`, `dispatcherStatus: 200`.

## Cleanup

To stop and remove all multi-tier containers and the Docker network cleanly (teardown evidence in [`docs/evidence/teardown.log`](docs/evidence/teardown.log)):

```bash
docker compose down
```
