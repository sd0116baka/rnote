#!/usr/bin/env python3
"""Choose an available iPad without relying on machine-specific UUIDs."""
import json
import subprocess
import sys

devices = json.loads(subprocess.check_output(["xcrun", "simctl", "list", "devices", "available", "-j"]))
ipads = [d for group in devices["devices"].values() for d in group if d.get("isAvailable") and (d["name"].startswith("iPad") or "iPad" in d.get("deviceTypeIdentifier", ""))]
if not ipads:
    sys.exit("No iPad simulator is installed. Install an iOS runtime in Xcode.")
ipads.sort(key=lambda d: (d["state"] != "Booted", "Pro 11" not in d["name"], d["name"]))
print(ipads[0]["udid"])
