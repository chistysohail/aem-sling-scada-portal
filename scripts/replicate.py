#!/usr/bin/env python3
"""Lightweight CLI helper to trigger Author -> Publish incident replication via POST /bin/scada/replicate."""

from __future__ import annotations

import argparse
import json
import sys

import requests

DEFAULT_REPLICATE_URL = "http://localhost:8080/bin/scada/replicate"


def replicate(
    path: str,
    replicate_url: str = DEFAULT_REPLICATE_URL,
    user: str = "admin",
    password: str = "admin",
    timeout: int = 10,
) -> dict:
    resp = requests.post(
        replicate_url,
        data={"path": path},
        auth=(user, password),
        headers={"Accept": "application/json"},
        timeout=timeout,
    )
    resp.raise_for_status()
    return resp.json()


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Push an incident node from Sling Author (:8080) to Sling Publish (:8081) and invalidate Dispatcher."
    )
    parser.add_argument("path", help="JCR path to replicate (e.g. /content/scada/incidents/inc-001)")
    parser.add_argument("--url", default=DEFAULT_REPLICATE_URL, help=f"Replication endpoint (default: {DEFAULT_REPLICATE_URL})")
    parser.add_argument("--user", default="admin", help="Author username (default: admin)")
    parser.add_argument("--password", default="admin", help="Author password (default: admin)")
    args = parser.parse_args()

    result = replicate(args.path, replicate_url=args.url, user=args.user, password=args.password)
    print(json.dumps(result, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
