"""Unit tests for scada_sim.py."""

import random
from unittest.mock import MagicMock, patch

import scada_sim


def test_generate_mock_alert_structure():
    rng = random.Random(42)
    for _ in range(20):
        alert = scada_sim.generate_mock_alert(rng=rng)
        assert alert["assetId"] in {"PUMP-02", "TURB-01", "VALVE-07"}
        assert alert["severity"] in {"WARNING", "CRITICAL"}
        assert alert["alertMessage"]
        assert "1. " in alert["aiSop"]
        assert "2. " in alert["aiSop"]
        assert "3. " in alert["aiSop"]


def test_build_sling_payload():
    alert = {
        "assetId": "PUMP-02",
        "severity": "CRITICAL",
        "alertMessage": "Severe Bearing Overheat (101.2 C) - Seal Failure Imminent",
        "aiSop": "1. Step one. 2. Step two. 3. Step three.",
    }
    payload = scada_sim.build_sling_payload(alert)
    assert payload["jcr:primaryType"] == "nt:unstructured"
    assert payload["sling:resourceType"] == "scada/components/incident"
    assert payload["assetId"] == "PUMP-02"
    assert payload["severity"] == "CRITICAL"
    assert payload["alertMessage"] == alert["alertMessage"]
    assert payload["aiSop"] == alert["aiSop"]


@patch("scada_sim.requests.get")
@patch("scada_sim.requests.post")
def test_post_incident(mock_post, mock_get):
    post_resp = MagicMock(status_code=201)
    mock_post.return_value = post_resp

    json_resp = MagicMock(status_code=200)
    json_resp.json.return_value = {
        "jcr:primaryType": "nt:unstructured",
        "sling:resourceType": "scada/components/incident",
        "assetId": "VALVE-07",
        "severity": "WARNING",
        "alertMessage": "Actuator Position Drift (10.5% Deviation from Setpoint)",
        "aiSop": "1. Check air. 2. Manual test. 3. Calibrate.",
    }
    html_resp = MagicMock(status_code=200)
    mock_get.side_effect = [json_resp, html_resp]

    alert = {
        "assetId": "VALVE-07",
        "severity": "WARNING",
        "alertMessage": "Actuator Position Drift (10.5% Deviation from Setpoint)",
        "aiSop": "1. Check air. 2. Manual test. 3. Calibrate.",
    }
    result = scada_sim.post_incident(alert=alert, timestamp=1700000000)

    expected_url = "http://localhost:8080/content/scada/incidents/inc-1700000000"
    assert result["incident_url"] == expected_url
    assert result["json_url"] == f"{expected_url}.json"
    assert result["html_url"] == f"{expected_url}.html"
    assert result["html_status"] == 200
    assert result["json_data"]["assetId"] == "VALVE-07"

    mock_post.assert_called_once()
    call_args, call_kwargs = mock_post.call_args
    assert call_args[0] == expected_url
    assert call_kwargs["auth"] == ("admin", "admin")
    assert call_kwargs["data"]["jcr:primaryType"] == "nt:unstructured"
    assert call_kwargs["data"]["sling:resourceType"] == "scada/components/incident"


@patch("scada_sim.requests.post")
def test_replicate_incident(mock_post):
    rep_resp = MagicMock(status_code=200)
    rep_resp.json.return_value = {
        "replicated": True,
        "path": "/content/scada/incidents/inc-001",
        "publishStatus": 200,
        "cacheInvalidated": True,
        "dispatcherStatus": 200,
    }
    mock_post.return_value = rep_resp

    result = scada_sim.replicate_incident("/content/scada/incidents/inc-001")

    assert result["replicated"] is True
    assert result["cacheInvalidated"] is True
    mock_post.assert_called_once()
    call_args, call_kwargs = mock_post.call_args
    assert call_args[0] == "http://localhost:8080/bin/scada/replicate"
    assert call_kwargs["data"] == {"path": "/content/scada/incidents/inc-001"}
    assert call_kwargs["auth"] == ("admin", "admin")


@patch("scada_sim.requests.get")
@patch("scada_sim.requests.post")
def test_post_incident_with_replication(mock_post, mock_get):
    post_resp = MagicMock(status_code=201)
    rep_resp = MagicMock(status_code=200)
    rep_resp.json.return_value = {
        "replicated": True,
        "path": "/content/scada/incidents/inc-1700000001",
        "cacheInvalidated": True,
    }
    mock_post.side_effect = [post_resp, rep_resp]

    json_resp = MagicMock(status_code=200)
    json_resp.json.return_value = {"assetId": "PUMP-02", "severity": "CRITICAL"}
    html_resp = MagicMock(status_code=200)
    mock_get.side_effect = [json_resp, html_resp]

    alert = {
        "assetId": "PUMP-02",
        "severity": "CRITICAL",
        "alertMessage": "Severe Bearing Overheat (101.0 C)",
        "aiSop": "1. Step one. 2. Step two. 3. Step three.",
    }
    result = scada_sim.post_incident(alert=alert, timestamp=1700000001, replicate=True)

    assert result["replication"]["replicated"] is True
    assert result["replication"]["cacheInvalidated"] is True
    assert mock_post.call_count == 2
    second_args, second_kwargs = mock_post.call_args_list[1]
    assert second_args[0] == "http://localhost:8080/bin/scada/replicate"
    assert second_kwargs["data"] == {"path": "/content/scada/incidents/inc-1700000001"}

