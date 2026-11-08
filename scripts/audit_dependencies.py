#!/usr/bin/env python3
"""Read-only OSV query of resolved runtime Maven dependencies. No credentials."""
import json
import pathlib
import urllib.request

inventory = pathlib.Path("app/build/reports/runtime-dependencies.txt")
coordinates = inventory.read_text().splitlines()
queries = []
for coordinate in coordinates:
    group, artifact, version = coordinate.split(":")
    queries.append({"package": {"ecosystem": "Maven", "name": f"{group}:{artifact}"}, "version": version})
request = urllib.request.Request("https://api.osv.dev/v1/querybatch", json.dumps({"queries": queries}).encode(), {"Content-Type": "application/json"})
with urllib.request.urlopen(request, timeout=60) as response:
    result = json.load(response)
report = {"source": "https://api.osv.dev/v1/querybatch", "packages": len(coordinates), "findings": []}
for coordinate, item in zip(coordinates, result["results"]):
    if item.get("vulns"):
        report["findings"].append({"coordinate": coordinate, "advisories": [v["id"] for v in item["vulns"]]})
pathlib.Path("app/build/reports/osv-audit.json").write_text(json.dumps(report, indent=2))
print(json.dumps(report, indent=2))
