#!/usr/bin/env python3
"""Writes the ends of the Dutch metro platforms from OpenStreetMap, for the
phone's "Board at the front" (docs/routing.md, "Inside stations").

Platforms hardly ever move, so the app ships them instead of asking a server:
run this again when a line opens. One line per platform: lat lon lat lon.
"""
import json
import math
import pathlib
import urllib.parse
import urllib.request

OUT = pathlib.Path(__file__).parent.parent / "android/app/src/main/resources/stations/metro-platforms.txt"
QUERY = """[out:json][timeout:90];
area["ISO3166-1"="NL"][admin_level=2]->.nl;
(nwr(area.nl)[railway=platform][subway=yes];nwr(area.nl)[public_transport=platform][subway=yes];);
out tags geom;"""
# Shorter ones are single stairs or pieces of a platform.
MIN_METRES = 60


def metres(a, b):
    return math.hypot((a[0] - b[0]) * 111195.08, (a[1] - b[1]) * 111195.08 * math.cos(math.radians(a[0])))


def main():
    request = urllib.request.Request(
        "https://overpass-api.de/api/interpreter",
        data=urllib.parse.urlencode({"data": QUERY}).encode(),
        headers={"User-Agent": "metro-platforms/1.0"},
    )
    with urllib.request.urlopen(request, timeout=120) as response:
        elements = json.load(response)["elements"]
    lines = set()
    for element in elements:
        geometry = element.get("geometry") or [
            p for m in element.get("members", []) if m.get("role") != "inner" for p in m.get("geometry", [])
        ]
        points = [(p["lat"], p["lon"]) for p in geometry if p]
        ends = max(((a, b) for a in points for b in points), key=lambda e: metres(*e), default=None)
        if ends and metres(*ends) >= MIN_METRES:
            a, b = sorted(ends)
            lines.add("%.5f %.5f %.5f %.5f" % (*a, *b))
    if len(lines) < 100:
        raise SystemExit(f"only {len(lines)} platforms: keeping the old file")
    OUT.parent.mkdir(parents=True, exist_ok=True)
    header = "# Ends of the Dutch metro platforms: scripts/metro-platforms.py. (c) OpenStreetMap contributors, ODbL.\n"
    OUT.write_text(header + "\n".join(sorted(lines)) + "\n")
    print(f"{len(lines)} platforms in {OUT}")


main()
