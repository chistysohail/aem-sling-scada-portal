# AI-Assisted SCADA Incident & SOP Portal (AEM / Apache Sling Stack)

An open-source **AI-Assisted SCADA Incident & Standard Operating Procedure (SOP) Portal** built on the core **Adobe Experience Manager (AEM) / Apache Sling** technology stack.

A Python SCADA simulator generates realistic industrial telemetry alerts paired with 3-step AI-recommended SOPs and publishes them into the **JCR (Apache Jackrabbit Oak)** repository via the **Sling POST Servlet**. Incidents are rendered both as styled server-side HTML pages using **HTL (Sightly)** and as enriched headless JSON APIs via a custom **Java OSGi Sling Model** with the **Jackson Exporter**.

## Architecture

```mermaid
flowchart LR
    SIM["Python SCADA Simulator<br/>(simulator/scada_sim.py)"]
    POST["Sling POST Servlet<br/>/content/scada/incidents/inc-*"]
    JCR[("JCR / Jackrabbit Oak<br/>nt:unstructured nodes")]
    HTL["HTL Template<br/>/apps/scada/components/incident/incident.html"]
    OSGI["OSGi Bundle / Sling Model<br/>ScadaIncidentModel.java"]
    UI["Operator Portal (.html)"]
    API["Headless API (.model.json / .json)"]

    SIM -->|"HTTP POST (form data)"| POST
    POST --> JCR
    JCR -->|"sling:resourceType"| HTL --> UI
    JCR -->|"Resource -> Model + Jackson Exporter"| OSGI --> API
```

## AEM Technology Stack Mapping

| Project Component | Path | AEM / Open-Source Technology | Role in Portal |
| :--- | :--- | :--- | :--- |
| **OSGi Bundle & Sling Model** | [`scada-osgi-bundle/`](scada-osgi-bundle/) | **Apache Felix (OSGi)** + **Sling Models** | Packages `ScadaIncidentModel` as an OSGi bundle (`bnd-maven-plugin`), adapts JCR `Resource` nodes, and computes business logic (`priorityLevel`, `escalated`). |
| **Headless JSON Exporter** | [`ScadaIncidentModel.java`](scada-osgi-bundle/src/main/java/com/scada/models/ScadaIncidentModel.java) | **Sling Models Jackson Exporter** (`@Exporter`) | Exposes computed Sling Model fields at `<incident-path>.model.json` for external dashboards and AI/mobile consumers. |
| **RESTful Web Framework** | Apache Sling Runtime | **Apache Sling** | Maps JCR paths to `sling:resourceType = scada/components/incident`, handles content ingestion via `SlingPostServlet`, and routes `.html`, `.json`, and `.model.json` extensions. |
| **Content Repository** | `/content/scada/incidents/*` | **JCR (Apache Jackrabbit Oak)** | Persists each SCADA incident as an `nt:unstructured` node with properties (`assetId`, `severity`, `alertMessage`, `aiSop`). |
| **HTML Template** | [`sling-htl/incident.html`](sling-htl/incident.html) | **HTL (HTML Template Language / Sightly)** | Renders operator-facing incident cards with conditional severity badges (`data-sly-test`) and XSS-safe `${properties.*}` expressions. |
| **SCADA Alert Simulator** | [`simulator/scada_sim.py`](simulator/scada_sim.py) | **Python (`requests`)** | Simulates `PUMP-02`, `TURB-01`, and `VALVE-07` warnings/critical alerts with 3-step AI SOPs and verifies `.json` and `.html` endpoints. |

## Repository Structure

```text
aem-scada-project/
├── scada-osgi-bundle/          # Maven Java 17 OSGi bundle & Sling Model + JUnit 5 tests
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/scada/models/ScadaIncidentModel.java
│       └── test/java/com/scada/models/ScadaIncidentModelTest.java
├── simulator/                  # Python SCADA alert generator & pytest unit tests
│   ├── scada_sim.py
│   └── test_scada_sim.py
├── sling-htl/                  # HTL (Sightly) component template
│   └── incident.html
├── .gitignore
└── README.md
```

## Quick Start

### Prerequisites

- **Docker** (to run Apache Sling)
- **Java 17+** and **Maven 3.8+** (to build the OSGi bundle)
- **Python 3.10+** with `requests` and `pytest` (`pip install requests pytest`)

### 1. Start Apache Sling in Docker

```bash
docker run -d --name aem-scada -p 8080:8080 apache/sling:latest
```

Wait ~20–30 seconds for Sling to finish starting, then verify it is up:

```bash
curl -u admin:admin http://localhost:8080/system/console/bundles.json | head -c 200
```

### 2. Upload the HTL Template

Create the component folder path under `/apps` and upload `sling-htl/incident.html`:

```bash
curl -u admin:admin -F "jcr:primaryType=sling:Folder" http://localhost:8080/apps/scada
curl -u admin:admin -F "jcr:primaryType=sling:Folder" http://localhost:8080/apps/scada/components
curl -u admin:admin -F "jcr:primaryType=sling:Folder" http://localhost:8080/apps/scada/components/incident
curl -u admin:admin -T sling-htl/incident.html http://localhost:8080/apps/scada/components/incident/incident.html
```

### 3. Build and Deploy the OSGi Bundle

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

### 4. Run the Python SCADA Simulator

```bash
python3 simulator/scada_sim.py
```

The script posts a randomized incident to `/content/scada/incidents/inc-<timestamp>`, prints the raw JSON response, and verifies the rendered `.html` page.

### 5. Run Unit Tests

```bash
# Java OSGi Sling Model tests (JUnit 5)
mvn -f scada-osgi-bundle/pom.xml test

# Python simulator tests (pytest)
pytest simulator/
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

### View Rendered HTL Page (`.html`)

```bash
curl -u admin:admin http://localhost:8080/content/scada/incidents/inc-001.html
```

Or open `http://localhost:8080/content/scada/incidents/inc-001.html` in a browser.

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
