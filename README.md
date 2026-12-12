# AI-Assisted SCADA Incident & SOP Portal (AEM / Apache Sling Stack)

An open-source **AI-Assisted SCADA Incident & Standard Operating Procedure (SOP) Portal** built across all **6 layers of the Adobe Experience Manager (AEM) / Apache Sling** architecture.

A Python SCADA simulator generates realistic industrial telemetry alerts paired with 3-step AI-recommended SOPs and publishes them into the **JCR (Apache Jackrabbit Oak)** repository via the **Sling POST Servlet**. Incidents are rendered as server-side **HTL (Sightly)** detail cards and a filterable operations dashboard, exposed as enriched headless JSON APIs via a custom **Java OSGi Sling Model** with the **Jackson Exporter**, consumed by a zero-framework **Adobe Edge Delivery Services (EDS)** composable status page, and continuously verified by a **GitHub Actions CI/CD** pipeline.

## Architecture

```mermaid
flowchart LR
    SIM["Python SCADA Simulator<br/>(simulator/scada_sim.py)"]
    POST["Sling POST Servlet<br/>/content/scada/incidents/inc-*"]
    JCR[("Layer 1: JCR / Jackrabbit Oak<br/>/content/scada/incidents/*")]
    HTL["Layer 2: HTL Templates<br/>incident.html &amp; dashboard.html"]
    OSGI["Layer 3: OSGi / Sling Model<br/>ScadaIncidentModel.java"]
    UI["Operator Portal &amp; Dashboard<br/>(.html)"]
    API["Layer 4: Headless JSON API<br/>(.model.json / .1.json)"]
    EDS["Layer 5: EDS Status Page<br/>eds-status-page/ (Vanilla JS/CSS)"]
    CI["Layer 6: GitHub Actions CI<br/>.github/workflows/ci.yml"]

    SIM -->|"HTTP POST (form data)"| POST
    POST --> JCR
    JCR -->|"sling:resourceType"| HTL --> UI
    JCR -->|"Resource -> Model + Jackson Exporter"| OSGI --> API
    OSGI -->|"data-sly-use"| HTL
    API -->|"fetch() + offline snapshot fallback"| EDS
    CI -.->|"Builds &amp; tests OSGi + Simulator"| OSGI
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

## Repository Structure

```text
aem-scada-project/
├── .github/
│   └── workflows/
│       └── ci.yml                       # Layer 6: GitHub Actions CI/CD (OSGi Maven + Python pytest)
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
├── scada-osgi-bundle/                   # Layers 3–4: Maven Java 17 OSGi bundle, Sling Model & JUnit 5 tests
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/scada/models/ScadaIncidentModel.java
│       └── test/java/com/scada/models/ScadaIncidentModelTest.java
├── simulator/                           # Layer 4: Python SCADA alert generator & pytest unit tests
│   ├── scada_sim.py
│   └── test_scada_sim.py
├── sling-htl/                           # Layer 2: HTL (Sightly) component templates
│   ├── incident.html                    # Single incident detail card (wired via data-sly-use)
│   └── dashboard.html                   # Multi-incident dashboard with severity filtering
├── .gitignore
└── README.md
```

## Quick Start

### Prerequisites

- **Docker** (to run Apache Sling)
- **Java 17+** (or Java 21, as used in CI) and **Maven 3.8+** (to build the OSGi bundle)
- **Python 3.10+** with `requests` and `pytest` (`pip install requests pytest`)

### 1. Start Apache Sling in Docker (Layer 1)

```bash
docker run -d --name aem-scada -p 8080:8080 apache/sling:latest
```

Wait ~20–30 seconds for Sling to finish starting, then verify it is up:

```bash
curl -u admin:admin http://localhost:8080/system/console/bundles.json | head -c 200
```

### 2. Upload the HTL Templates & Configure Dashboard Folder (Layer 2)

Create the component folder paths under `/apps/scada/components`, upload both `incident.html` and `dashboard.html`, and bind `/content/scada/incidents` to the dashboard component:

```bash
curl -u admin:admin -F "jcr:primaryType=sling:Folder" http://localhost:8080/apps/scada
curl -u admin:admin -F "jcr:primaryType=sling:Folder" http://localhost:8080/apps/scada/components
curl -u admin:admin -F "jcr:primaryType=sling:Folder" http://localhost:8080/apps/scada/components/incident
curl -u admin:admin -F "jcr:primaryType=sling:Folder" http://localhost:8080/apps/scada/components/dashboard

curl -u admin:admin -T sling-htl/incident.html http://localhost:8080/apps/scada/components/incident/incident.html
curl -u admin:admin -T sling-htl/dashboard.html http://localhost:8080/apps/scada/components/dashboard/dashboard.html

curl -u admin:admin \
  -F "jcr:primaryType=sling:OrderedFolder" \
  -F "sling:resourceType=scada/components/dashboard" \
  http://localhost:8080/content/scada/incidents
```

### 3. Build and Deploy the OSGi Bundle (Layers 3 & 4)

Build the Maven bundle (which also runs JUnit 5 tests) and install/start it in the Apache Felix Web Console:

```bash
cd scada-osgi-bundle
mvn clean package
curl -u admin:admin \
  -F action=install \
  -F bundlestartlevel=20 \
  -F bundlestart=start \
  -F bundlefile=@target/scada-osgi-bundle-1.0.0.jar \
  http://localhost:8080/system/console/bundles
cd ..
```

Verify the bundle is **Active** at `http://localhost:8080/system/console/bundles` (credentials: `admin` / `admin`).

### 4. Run the Python SCADA Simulator & View HTL Dashboard (Layer 4)

```bash
python3 simulator/scada_sim.py
```

The script posts a randomized incident to `/content/scada/incidents/inc-<timestamp>`, prints the raw JSON response, and verifies the rendered `.html` page.

Open the HTL Operations Dashboard in your browser to filter all incidents by severity:

```text
http://localhost:8080/content/scada/incidents.html
```

### 5. Launch the EDS-Style Public Plant Status Page (Layer 5)

Serve `eds-status-page/` using any static HTTP server (zero build step, zero npm packages):

```bash
python3 -m http.server 3000 --directory eds-status-page
```

Open `http://localhost:3000` in your browser. The `blocks/scada-status/` EDS block attempts to fetch live incident data from `http://localhost:8080/content/scada/incidents.1.json` and automatically falls back to `eds-status-page/data/incidents-snapshot.json` for offline or GitHub Pages viewing.

### 6. Run Unit Tests & CI Checks Locally (Layer 6)

The GitHub Actions workflow (`.github/workflows/ci.yml`) runs these two suites automatically on every push and pull request to `main`:

```bash
# Java OSGi Sling Model build & JUnit 5 tests
mvn -B -f scada-osgi-bundle/pom.xml clean package

# Python simulator unit tests (pytest)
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

All automated unit tests and live end-to-end Apache Sling dispatch checks were executed and verified locally against the running stack.

### 1. Java OSGi Unit Tests (`mvn -B clean package`)

Command:

```bash
mvn -B -f scada-osgi-bundle/pom.xml clean package
```

Verified output (**5 passed, 0 failed** in `com.scada.models.ScadaIncidentModelTest`):

```text
[INFO] --- maven-surefire-plugin:3.2.5:test (default-test) @ scada-osgi-bundle ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO]
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.scada.models.ScadaIncidentModelTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.273 s -- in com.scada.models.ScadaIncidentModelTest
[INFO]
[INFO] Results:
[INFO]
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
[INFO]
[INFO] --- maven-jar-plugin:3.3.0:jar (default-jar) @ scada-osgi-bundle ---
[INFO] Building jar: /home/db/aem-scada-project/scada-osgi-bundle/target/scada-osgi-bundle-1.0.0.jar
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
```

### 2. Python SCADA Simulator Tests (`pytest -v simulator/`)

Command:

```bash
pytest -v simulator/
```

Verified output (**3 passed, 0 failed** in `simulator/test_scada_sim.py`):

```text
============================= test session starts ==============================
platform linux -- Python 3.12.3, pytest-9.2.0, pluggy-1.7.0 -- /home/db/venv/bin/python3
cachedir: .pytest_cache
rootdir: /home/db/aem-scada-project
collecting ...
collected 3 items

simulator/test_scada_sim.py::test_generate_mock_alert_structure PASSED   [ 33%]
simulator/test_scada_sim.py::test_build_sling_payload PASSED             [ 66%]
simulator/test_scada_sim.py::test_post_incident PASSED                   [100%]

============================== 3 passed in 0.06s ===============================
```

### 3. Live E2E Apache Sling Dispatch Verification

Verified against the live `aem-scada` Docker container (`http://localhost:8080`) using a freshly created `OPEN` incident (`/content/scada/incidents/inc-e2e-dispatch`):

#### A. GET Before Dispatch (`.model.json` & Detail HTML)

```bash
curl -s -u admin:admin http://localhost:8080/content/scada/incidents/inc-e2e-dispatch.model.json | python3 -m json.tool
```

```json
{
    "assetId": "COMP-04",
    "severity": "CRITICAL",
    "alertMessage": "High Discharge Pressure (145 PSI)",
    "aiSop": "1. Verify suction valve position. 2. Check cooling water flow. 3. Initiate controlled bypass if pressure exceeds 150 PSI.",
    "status": "OPEN",
    "dispatchedTo": "",
    "dispatched": false,
    "priorityLevel": "P1 - IMMEDIATE DISPATCH",
    "escalated": true
}
```

Detail HTML (`inc-e2e-dispatch.html`) before dispatch renders the interactive dispatch form (`#dispatch-form` and `"Dispatch Field Crew"` submit button).

#### B. POST Interactive Dispatch (`status=DISPATCHED` & `dispatchedTo`)

```bash
curl -s -i -u admin:admin \
  -H "Accept: application/json" \
  -d "status=DISPATCHED" \
  --data-urlencode "dispatchedTo=Ops Team Alpha" \
  http://localhost:8080/content/scada/incidents/inc-e2e-dispatch
```

```text
HTTP/1.1 200 OK
Content-Type: application/json;charset=utf-8

{"referer":"","path":"/content/scada/incidents/inc-e2e-dispatch","parentLocation":"/scada/incidents","location":"/scada/incidents/inc-e2e-dispatch","status.message":"OK","title":"Content modified /content/scada/incidents/inc-e2e-dispatch","status.code":200,"changes":[{"type":"modified","argument":"/content/scada/incidents/inc-e2e-dispatch/status"},{"type":"modified","argument":"/content/scada/incidents/inc-e2e-dispatch/dispatchedTo"}]}
```

#### C. GET After Dispatch (`.model.json` showing `"dispatched": true`)

```bash
curl -s -u admin:admin http://localhost:8080/content/scada/incidents/inc-e2e-dispatch.model.json | python3 -m json.tool
```

```json
{
    "assetId": "COMP-04",
    "severity": "CRITICAL",
    "alertMessage": "High Discharge Pressure (145 PSI)",
    "aiSop": "1. Verify suction valve position. 2. Check cooling water flow. 3. Initiate controlled bypass if pressure exceeds 150 PSI.",
    "status": "DISPATCHED",
    "dispatchedTo": "Ops Team Alpha",
    "dispatched": true,
    "priorityLevel": "P1 - IMMEDIATE DISPATCH",
    "escalated": true
}
```

#### D. Updated Detail & Dashboard HTL Views (`.html`)

- **Incident Detail (`inc-e2e-dispatch.html`)**: Replaces the dispatch form with the green confirmation banner and badge:
  ```html
  DISPATCHED<span> &mdash; Crew Assigned: Ops Team Alpha</span>
  <span ...>DISPATCHED</span>
  <span ...>Field crew dispatched<span>: Ops Team Alpha</span></span>
  ```
- **Operations Dashboard (`/content/scada/incidents.html`)**: Updates the incident card with `data-status="DISPATCHED"`, the green `DISPATCHED` status pill, and assigned crew metadata:
  ```html
  <article class="incident-card" data-severity="CRITICAL" data-status="DISPATCHED">
    ...
    <p class="dispatched-crew">Dispatched to: Ops Team Alpha</p>
  ```

## Cleanup

To stop and remove the local Apache Sling container:

```bash
docker rm -f aem-scada
```
