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

## Cleanup

To stop and remove the local Apache Sling container:

```bash
docker rm -f aem-scada
```
