# AI-Assisted SCADA Incident & SOP Portal (AEM / Apache Sling Stack)

An open-source **AI-Assisted SCADA Incident & Standard Operating Procedure (SOP) Portal** built across all **6 layers of the Adobe Experience Manager (AEM) / Apache Sling** architecture, running as a **production-style multi-tier Docker Compose topology (Author -> Publish -> Apache Dispatcher)**.

A Python SCADA simulator generates realistic industrial telemetry alerts paired with 3-step AI-recommended SOPs and publishes them into the **Sling Author (`:8080`)** JCR repository (Apache Jackrabbit Oak) via the **Sling POST Servlet**. Operators dispatch field crews on Author, triggering the custom OSGi **Replication Servlet (`POST /bin/scada/replicate`)**, which pushes the updated incident node to the read-only **Sling Publish (`:8081`)** tier and fires an AEM-style **Dispatcher cache-invalidation hook (`POST /dispatcher/invalidate.cache`)** on **Apache HTTP Server (`httpd:2.4` on `:8088`)**. The Dispatcher enforces deny-first security filters (blocking `/system/console`, `/crx`, `.infinity.json`, and writes) while caching allowed `.html`, `.model.json`, and `.1.json` responses on disk via `mod_cache_disk` with `X-Cache` / `Age` headers.

## Multi-Tier AEM Architecture

```mermaid
flowchart LR
    SIM["Python SCADA Simulator<br/>(simulator/scada_sim.py)"]
    OPS["Authenticated Operator<br/>(Author Dispatch UI)"]

    subgraph AUTHOR_TIER ["Author Tier (:8080 · SCADA_RUN_MODE=author)"]
        AUTH_JCR[("Sling Author + JCR Oak<br/>/content/scada/incidents/*")]
        AUTH_OSGI["OSGi Bundle<br/>ScadaIncidentModel + ScadaRunModeModel<br/>POST /bin/scada/replicate"]
        AUTH_HTL["HTL Views (Editable)<br/>incident.html + dashboard.html"]
    end

    subgraph PUBLISH_TIER ["Publish Tier (:8081 · SCADA_RUN_MODE=publish)"]
        PUB_JCR[("Sling Publish (Read-Only)<br/>/content/scada/incidents/*")]
        PUB_HTL["HTL Views (Read-Only) +<br/>Jackson Exporter (.model.json / .1.json)"]
    end

    subgraph DISPATCHER_TIER ["Apache Dispatcher Tier (:8088 · httpd:2.4)"]
        FILTER["Deny-First Security Filters<br/>403: /system/console, /crx, .infinity.json<br/>Allow: /content/scada/*.html &amp; *.model.json"]
        CACHE["mod_cache / mod_cache_disk<br/>X-Cache (HIT/MISS) &amp; Age Headers<br/>POST /dispatcher/invalidate.cache"]
    end

    PUBLIC["Public Consumers &amp; Layer 5 EDS Page<br/>(eds-status-page/ Vanilla JS/CSS)"]
    CI["Layer 6: GitHub Actions CI<br/>.github/workflows/ci.yml"]

    SIM -->|"HTTP POST (SlingPostServlet)"| AUTH_JCR
    OPS -->|"Dispatch Crew (POST)"| AUTH_HTL
    AUTH_JCR --> AUTH_HTL
    AUTH_JCR --> AUTH_OSGI
    AUTH_OSGI -->|"1. Replicate Node (HTTP POST)"| PUB_JCR
    AUTH_OSGI -->|"2. CQ-Action: Activate (Cache Flush)"| CACHE
    PUB_JCR --> PUB_HTL
    PUBLIC -->|"GET /content/scada/*.html | *.model.json"| FILTER
    FILTER --> CACHE
    CACHE -->|"Cache MISS Proxy"| PUB_HTL
    CI -.->|"Builds &amp; tests OSGi (14) + Simulator (5)"| AUTH_OSGI
```

## AEM Technology Stack Mapping (All 6 Layers)

| AEM Layer | Project Component | Path | AEM / Open-Source Technology | Role in Portal |
| :--- | :--- | :--- | :--- | :--- |
| **Layer 1: Content Repository** | **JCR Node Tree** | `/content/scada/incidents/*` | **JCR (Apache Jackrabbit Oak)** | Persists the incidents folder (`sling:OrderedFolder`) and each SCADA incident as an `nt:unstructured` node (`assetId`, `severity`, `alertMessage`, `aiSop`). |
| **Layer 2: Web Framework & Templates** | **HTL Incident & Dashboard Views** | [`sling-htl/incident.html`](sling-htl/incident.html), [`sling-htl/dashboard.html`](sling-htl/dashboard.html) | **Apache Sling** + **HTL (Sightly)** | Maps `sling:resourceType` to server-side HTL templates: `incident.html` binds `ScadaIncidentModel` via `data-sly-use`, and `dashboard.html` lists child incidents (`data-sly-list`) with live severity filtering. |
| **Layer 3: Backend Logic & OSGi** | **OSGi Bundle & Sling Model** | [`scada-osgi-bundle/`](scada-osgi-bundle/) | **Apache Felix (OSGi)** + **Sling Models** | Packages `ScadaIncidentModel` as an OSGi bundle (`bnd-maven-plugin`), adapts JCR `Resource` nodes, computes `priorityLevel` and `escalated`, and verifies logic with JUnit 5 tests. |
| **Layer 4: Headless API & Ingestion** | **Jackson Exporter & SCADA Simulator** | [`ScadaIncidentModel.java`](scada-osgi-bundle/src/main/java/com/scada/models/ScadaIncidentModel.java), [`simulator/scada_sim.py`](simulator/scada_sim.py) | **Sling Models Jackson Exporter** (`@Exporter`) + **Python (`requests`)** | Exposes enriched model JSON at `<incident>.model.json` and folder telemetry at `/content/scada/incidents.1.json`; simulates `PUMP-02`, `TURB-01`, and `VALVE-07` alerts with 3-step AI SOPs. |
| **Layer 5: Modern Edge Frontend** | **EDS Plant Status Page** | [`eds-status-page/`](eds-status-page/) | **Adobe Edge Delivery Services (EDS)** (Zero-Framework Vanilla JS/CSS) | Semantic `index.html` + `scripts/aem-eds.js` runtime + self-contained `blocks/scada-status/` block fetching `/content/scada/incidents.1.json` with automatic offline/GitHub Pages snapshot fallback. |
| **Layer 6: Cloud Manager-style CI/CD** | **Automated Build & Test Pipeline** | [`.github/workflows/ci.yml`](.github/workflows/ci.yml) | **GitHub Actions** (Java 21 Maven + Python 3.11 pytest) | Runs `mvn -B clean package` (verifying JUnit 5 tests and the OSGi JAR artifact) and `pytest -v` on every push and pull request to `main`. |

## AEM / Apache Sling vs. Enterprise Stack Analogy Table

For engineers coming from **.NET / Azure** or **Spring Boot / Modern Web** ecosystems—or anyone looking for a plain-English mental model—this table maps every layer of the AEM / Apache Sling SCADA portal to its enterprise equivalents and a soccer match analogy:

| Layer / Capability | AEM / Apache Sling (This Project) | Core Responsibility | .NET / Azure Equivalent | Spring Boot / Modern Web Equivalent | Layman Analogy (Soccer Match) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Layer 1** | **Apache Sling + JCR (Oak)** | Resource-first REST & hierarchical content store | ASP.NET Core + Azure Cosmos DB | Spring Web + MongoDB (Document Store) | **Official Match Sheet** — authoritative record of lineups, scores, and match events |
| **Layer 2** | **Java OSGi Bundle + Sling Models** | Modular runtime services & ViewModels | .NET DI Services + ViewModels | Spring Beans (`@Service`) + ViewModels / DTOs | **Referee & VAR Booth** — applies the rules, reviews incidents, and calculates official calls |
| **Layer 3** | **HTL (Sightly) Templates** | Secure server-side HTML rendering | ASP.NET Core Razor Pages | Thymeleaf Templates | **Stadium Scoreboard** — displays formatted live match details directly for the in-stadium crowd |
| **Layer 4** | **Sling Model Exporter (`.model.json`)** | Built-in headless JSON API | ASP.NET Core Web API (`[ApiController]`) | Spring `@RestController` + Jackson | **Live Broadcast Stats Feed** — structured live data stream delivered to broadcasters and apps |
| **Layer 5** | **EDS-style Vanilla JS Status Page** | Zero-framework edge-ready frontend | Azure Static Web App | React SPA (CDN / Edge-hosted) | **Lightweight Fan Ticker** — fast, bare-bones live score ticker for fans checking in anywhere |
| **Layer 6** | **GitHub Actions CI/CD + Maven/pytest** | Automated build & test pipeline | Azure DevOps Pipelines | GitHub Actions + Maven / pytest | **Pre-Match Training Drills** — routine checks and scrimmages verifying the team before kickoff |
| **Interactive Dispatch** | **Sling POST Servlet** | Direct resource mutation without custom controller boilerplate | Custom `[HttpPost]` Controller + EF Core | Custom `@PostMapping` Controller + Spring Data JPA | **Substitutions** — direct touchline updates that immediately change the official match sheet |
| **Author -> Publish Split & Replication** | **Sling Author (`:8080`) + `POST /bin/scada/replicate` -> Sling Publish (`:8081`)** | Decoupled authenticated authoring vs. read-only public runtime with push replication | Staging/Admin CMS + Publishing Pipeline -> Read-Only Web App | Admin Service + Event/Sync Worker -> Public Read Replica | **Coaching Box -> Stadium Broadcast** — coaches plan changes privately, then officially announce them to the stadium |
| **Apache Dispatcher (`httpd:2.4`)** | **Reverse Proxy + Deny-First Filters + `mod_cache_disk` (`:8088`)** | Edge security filtering (`/system/console`, `/crx`, `.infinity.json` blocked) + disk caching & invalidation | Azure Front Door / WAF + Output Cache | Nginx / Varnish Reverse Proxy + WAF + Cache Purge | **Stadium Turnstiles & Replays** — security guards block restricted locker rooms while instant replays serve crowds fast |

## Repository Structure

```text
aem-scada-project/
├── .github/
│   └── workflows/
│       └── ci.yml                       # Layer 6: GitHub Actions CI/CD (OSGi Maven + Python pytest)
├── dispatcher/                          # Apache Dispatcher tier (httpd:2.4 on :8088)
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
├── scada-osgi-bundle/                   # Layers 3–4: Maven Java 17 OSGi bundle, Sling Models, Servlet & JUnit 5 tests
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/scada/
│       │   ├── models/ScadaIncidentModel.java
│       │   ├── models/ScadaRunModeModel.java
│       │   └── servlets/ScadaReplicationServlet.java   # POST /bin/scada/replicate
│       └── test/java/com/scada/
│           ├── models/ScadaIncidentModelTest.java
│           ├── models/ScadaRunModeModelTest.java
│           └── servlets/ScadaReplicationServletTest.java
├── scripts/
│   ├── bootstrap.sh                     # Provisions HTL templates, content tree & OSGi bundle on Author & Publish
│   └── replicate.py                     # Lightweight CLI helper calling POST /bin/scada/replicate
├── simulator/                           # Layer 4: Python SCADA alert generator & pytest unit tests
│   ├── scada_sim.py                     # Supports --replicate to auto-push to Publish + flush Dispatcher
│   └── test_scada_sim.py
├── sling-htl/                           # Layer 2: HTL (Sightly) component templates
│   ├── incident.html                    # Single incident card (run-mode aware: Author dispatch vs Publish read-only)
│   └── dashboard.html                   # Multi-incident dashboard with severity filtering
├── docker-compose.yml                   # Multi-tier Author (:8080) + Publish (:8081) + Dispatcher (:8088) stack
├── .gitignore
└── README.md
```

## Quick Start (Multi-Tier Author + Publish + Dispatcher)

### Prerequisites

- **Docker & Docker Compose v2** (`docker compose`)
- **Java 17+** (or Java 21, as used in CI) and **Maven 3.8+** (to build the OSGi bundle)
- **Python 3.10+** with `requests` and `pytest` (`pip install requests pytest`)

### 1. Build the OSGi Bundle (Layers 3 & 4)

```bash
mvn -B -f scada-osgi-bundle/pom.xml clean package
```

This runs all 14 JUnit 5 tests (`ScadaIncidentModelTest`, `ScadaRunModeModelTest`, `ScadaReplicationServletTest`) and produces `scada-osgi-bundle/target/scada-osgi-bundle-1.0.0.jar`.

### 2. Start the Multi-Tier Stack with Docker Compose

```bash
docker compose up -d --build
```

This starts all tiers automatically:
- **`sling-author`** (`http://localhost:8080`, `SCADA_RUN_MODE=author`): Authenticated authoring, dispatch, and replication (`POST /bin/scada/replicate`).
- **`sling-publish`** (`http://localhost:8081`, `SCADA_RUN_MODE=publish`): Read-only public Sling instance.
- **`dispatcher`** (`http://localhost:8088`, `httpd:2.4`): Deny-first security filters, `mod_cache_disk` response caching (`X-Cache` / `Age`), and cache-invalidation hook (`POST /dispatcher/invalidate.cache`).
- **`sling-bootstrap`**: One-shot init container that runs [`scripts/bootstrap.sh`](scripts/bootstrap.sh) once Author and Publish are healthy, uploading HTL templates, creating `/content/scada/incidents`, and installing `scada-osgi-bundle-1.0.0.jar` on both instances.

### 3. Generate & Replicate a SCADA Incident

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

### 5. Run Unit Tests & CI Checks Locally (Layer 6)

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

Verified output (**14 passed, 0 failed** — full log in [`docs/evidence/maven-tests.log`](docs/evidence/maven-tests.log)):

```text
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.scada.servlets.ScadaReplicationServletTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.448 s -- in com.scada.servlets.ScadaReplicationServletTest
[INFO] Running com.scada.models.ScadaRunModeModelTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.047 s -- in com.scada.models.ScadaRunModeModelTest
[INFO] Running com.scada.models.ScadaIncidentModelTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.054 s -- in com.scada.models.ScadaIncidentModelTest
[INFO]
[INFO] Results:
[INFO]
[INFO] Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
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
POST http://localhost:8088/content/scada/incidents/inc-multi-e2e.html -> HTTP 403
```

#### B. Apache Dispatcher `mod_cache_disk` Caching (`X-Cache` & `Age`)

```text
--- Request 1: GET /content/scada/incidents.html ---
HTTP/1.1 200 OK
Content-Type: text/html;charset=utf-8
X-Cache: MISS from dispatcher
X-Cache-Detail: "cache miss: attempting entity save" from dispatcher
X-Dispatcher: AEM-SCADA-Dispatcher

--- Request 2 (2s later): GET /content/scada/incidents.html ---
HTTP/1.1 200 OK
Age: 2
X-Cache: HIT from dispatcher
X-Cache-Detail: "cache hit" from dispatcher
X-Dispatcher: AEM-SCADA-Dispatcher
Content-Type: text/html;charset=utf-8
```

#### C. Author -> Publish Replication (`POST /bin/scada/replicate`) & Cache Invalidation

1. Created `inc-multi-e2e` on Author (`:8080`) -> `HTTP 201`; verified Publish (`:8081`) returned `HTTP 404` prior to replication.
2. Triggered `POST http://localhost:8080/bin/scada/replicate` (`path=/content/scada/incidents/inc-multi-e2e`):
   ```json
   {
       "replicated": true,
       "path": "/content/scada/incidents/inc-multi-e2e",
       "publishUrl": "http://sling-publish:8080/content/scada/incidents/inc-multi-e2e",
       "publishStatus": 201,
       "status": "OPEN",
       "dispatchedTo": "",
       "cacheInvalidated": true,
       "dispatcherStatus": 200
   }
   ```
3. Verified Dispatcher (`:8088/content/scada/incidents.html`) immediately returned `X-Cache: MISS from dispatcher` (cache invalidated) with `inc-multi-e2e` present, and `/content/scada/incidents/inc-multi-e2e.model.json` returned `200 OK` and cached (`MISS` -> `HIT`, `Age: 2`).
4. Verified run-mode isolation: Author (`:8080`) rendered `#dispatch-form`, while Publish/Dispatcher (`:8088`) rendered `Public Read-Only View` (omitting `#dispatch-form`), rejected `POST http://localhost:8081/bin/scada/replicate` with `HTTP 403`, and rejected anonymous writes to Publish (`HTTP 422`).
5. Dispatched `Ops Team Alpha` on Author (`:8080`), re-replicated via `POST /bin/scada/replicate` (`publishStatus: 200`, `cacheInvalidated: true`, `dispatcherStatus: 200`), and verified Dispatcher (`:8088/content/scada/incidents/inc-multi-e2e.model.json`) returned `X-Cache: MISS` with updated `"status": "DISPATCHED"`, `"dispatched": true`, `"dispatchedTo": "Ops Team Alpha"`.
6. Verified `python3 simulator/scada_sim.py --replicate` created a live incident on Author and replicated it end-to-end (`replicated: true`, `cacheInvalidated: true`, `dispatcherStatus: 200`).

## Cleanup

To stop and remove all multi-tier containers and the Docker network cleanly (teardown evidence in [`docs/evidence/teardown.log`](docs/evidence/teardown.log)):

```bash
docker compose down
```
