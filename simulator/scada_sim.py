#!/usr/bin/env python3
"""Mock SCADA alert generator and Apache Sling incident publisher."""

from __future__ import annotations

import argparse
import json
import random
import time
from typing import Any
from urllib.parse import urlparse

import requests

DEFAULT_BASE_URL = "http://localhost:8080/content/scada/incidents"
DEFAULT_REPLICATE_URL = "http://localhost:8080/bin/scada/replicate"
DEFAULT_AUTH = ("admin", "admin")

SCADA_SCENARIOS: dict[str, dict[str, dict[str, Any]]] = {
    "PUMP-02": {
        "WARNING": {
            "metric_range": (76.0, 86.0),
            "message_template": "Elevated Bearing Temperature ({val:.1f} C) and Cavitation Noise",
            "aiSop": (
                "1. Inspect suction strainer differential pressure for partial blockage. "
                "2. Verify lube oil level and cooling jacket flow rate. "
                "3. Schedule vibration spectrum check and prepare standby pump PUMP-03."
            ),
        },
        "CRITICAL": {
            "metric_range": (95.0, 112.0),
            "message_template": "Severe Bearing Overheat ({val:.1f} C) - Seal Failure Imminent",
            "aiSop": (
                "1. Immediately start standby pump PUMP-03 and transfer flow load. "
                "2. Execute controlled shutdown of PUMP-02 and isolate suction/discharge valves. "
                "3. Lock out breaker and dispatch mechanical crew to inspect mechanical seal."
            ),
        },
    },
    "TURB-01": {
        "WARNING": {
            "metric_range": (5.2, 7.4),
            "message_template": "Axial Shaft Vibration Above Threshold ({val:.1f} mm/s RMS)",
            "aiSop": (
                "1. Compare thrust bearing metal temperatures across all pads in historian. "
                "2. Reduce turbine load by 10% and monitor vibration trend over 15 minutes. "
                "3. Notify rotating equipment engineer for phase and alignment review."
            ),
        },
        "CRITICAL": {
            "metric_range": (11.5, 15.8),
            "message_template": "High-High Turbine Vibration Trip Risk ({val:.1f} mm/s RMS)",
            "aiSop": (
                "1. Initiate controlled turbine runback and alert grid dispatch immediately. "
                "2. Confirm lube oil header pressure and auxiliary oil pump auto-start readiness. "
                "3. Trigger emergency trip if vibration exceeds 16.0 mm/s or bearing temp spikes."
            ),
        },
    },
    "VALVE-07": {
        "WARNING": {
            "metric_range": (8.0, 14.5),
            "message_template": "Actuator Position Drift ({val:.1f}% Deviation from Setpoint)",
            "aiSop": (
                "1. Check instrument air supply pressure at the valve positioner regulator. "
                "2. Switch loop to manual control and verify stem travel responsiveness. "
                "3. Issue instrumentation work order to calibrate I/P transducer and positioner."
            ),
        },
        "CRITICAL": {
            "metric_range": (152.0, 178.0),
            "message_template": "Discharge Control Valve Stuck Closed - Upstream Pressure Surge ({val:.0f} PSI)",
            "aiSop": (
                "1. Open manual bypass valve BYP-07 to relieve upstream line pressure safely. "
                "2. Verify PSV-07 relief valve status and monitor downstream header pressure. "
                "3. Isolate actuator air supply and dispatch I&C technician for emergency stroke test."
            ),
        },
    },
}


def generate_mock_alert(rng: random.Random | None = None) -> dict[str, str]:
    """Generate a realistic mock SCADA alert with a matching 3-step AI SOP."""
    generator = rng or random
    asset_id = generator.choice(list(SCADA_SCENARIOS.keys()))
    severity = generator.choice(["WARNING", "CRITICAL"])
    scenario = SCADA_SCENARIOS[asset_id][severity]
    low, high = scenario["metric_range"]
    metric_value = generator.uniform(low, high)

    return {
        "assetId": asset_id,
        "severity": severity,
        "alertMessage": scenario["message_template"].format(val=metric_value),
        "aiSop": scenario["aiSop"],
    }


def build_sling_payload(alert: dict[str, str]) -> dict[str, str]:
    """Build the Apache Sling SlingPostServlet form payload for an incident node."""
    return {
        "jcr:primaryType": "nt:unstructured",
        "sling:resourceType": "scada/components/incident",
        "assetId": alert["assetId"],
        "severity": alert["severity"],
        "alertMessage": alert["alertMessage"],
        "aiSop": alert["aiSop"],
    }


def replicate_incident(
    incident_path: str,
    replicate_url: str = DEFAULT_REPLICATE_URL,
    auth: tuple[str, str] = DEFAULT_AUTH,
    timeout: int = 10,
) -> dict[str, Any]:
    """Trigger Author-to-Publish replication and Dispatcher cache invalidation via POST /bin/scada/replicate."""
    resp = requests.post(
        replicate_url,
        data={"path": incident_path},
        auth=auth,
        headers={"Accept": "application/json"},
        timeout=timeout,
    )
    resp.raise_for_status()
    return resp.json()


def post_incident(
    alert: dict[str, str] | None = None,
    base_url: str = DEFAULT_BASE_URL,
    auth: tuple[str, str] = DEFAULT_AUTH,
    timestamp: int | None = None,
    timeout: int = 10,
    replicate: bool = False,
    replicate_url: str = DEFAULT_REPLICATE_URL,
) -> dict[str, Any]:
    """POST a mock SCADA incident to Apache Sling and verify its .json and .html endpoints."""
    alert_data = alert or generate_mock_alert()
    payload = build_sling_payload(alert_data)
    ts = int(time.time()) if timestamp is None else timestamp
    incident_url = f"{base_url.rstrip('/')}/inc-{ts}"

    post_resp = requests.post(incident_url, data=payload, auth=auth, timeout=timeout)
    post_resp.raise_for_status()

    json_url = f"{incident_url}.json"
    html_url = f"{incident_url}.html"

    json_resp = requests.get(json_url, auth=auth, timeout=timeout)
    json_resp.raise_for_status()

    html_resp = requests.get(html_url, auth=auth, timeout=timeout)

    result: dict[str, Any] = {
        "incident_url": incident_url,
        "post_status": post_resp.status_code,
        "json_url": json_url,
        "json_data": json_resp.json(),
        "html_url": html_url,
        "html_status": html_resp.status_code,
    }

    if replicate:
        incident_path = urlparse(incident_url).path
        result["replication"] = replicate_incident(
            incident_path=incident_path,
            replicate_url=replicate_url,
            auth=auth,
            timeout=timeout,
        )

    return result


def main() -> None:
    parser = argparse.ArgumentParser(description="Publish a mock SCADA incident to Apache Sling Author.")
    parser.add_argument(
        "--replicate",
        action="store_true",
        help="Replicate the newly created incident from Author (:8080) to Publish (:8081) and invalidate Dispatcher.",
    )
    parser.add_argument(
        "--base-url",
        default=DEFAULT_BASE_URL,
        help=f"Sling Author incidents folder URL (default: {DEFAULT_BASE_URL})",
    )
    parser.add_argument(
        "--replicate-url",
        default=DEFAULT_REPLICATE_URL,
        help=f"Replication servlet endpoint URL (default: {DEFAULT_REPLICATE_URL})",
    )
    args = parser.parse_args()

    result = post_incident(
        base_url=args.base_url,
        replicate=args.replicate,
        replicate_url=args.replicate_url,
    )
    print(f"Created Incident: {result['incident_url']} (HTTP {result['post_status']})")
    print(f"JSON URL: {result['json_url']}")
    print(json.dumps(result["json_data"], indent=2))
    print(f"HTML URL: {result['html_url']} (HTTP {result['html_status']})")
    if "replication" in result:
        print("Replication Result:")
        print(json.dumps(result["replication"], indent=2))


if __name__ == "__main__":
    main()
