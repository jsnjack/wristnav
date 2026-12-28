#!/usr/bin/env python3
"""Compare what the watch felt on metro and train rides with the real stops.

Reads the phone's feel.log on standard input (make feel-log) and prints, for
each ride, the stops the watch felt, those set by the walker or GPS, and those
by the timetable, with the seconds between them; then how many of the stops
known for certain were felt within 20 s. docs/protocol.md, "feel".
"""
import base64
import json
import struct
import sys
import time
from collections import defaultdict

STOP_FELT, STOP_BY_TIME, STEP_MOVED, FLOOR_FELT, AT_STOP = 1, 2, 3, 4, 5
NEAR_SECONDS = 20


def clock(epoch):
    return time.strftime("%H:%M:%S", time.localtime(epoch))


def main():
    rides = defaultdict(list)
    for line in sys.stdin:
        try:
            block = json.loads(line)
            rides[(block["rs"], block["ride"])].append(block)
        except (ValueError, KeyError):
            continue
    if not rides:
        print("No recordings in feel.log yet: it fills on a trip by metro or train.")
        return
    known = found = 0
    for (recording, ride), blocks in sorted(rides.items()):
        blocks.sort(key=lambda b: b["at"])
        events = sorted(tuple(e) for b in blocks for e in b["ev"])
        seconds = sum(len(base64.b64decode(b["d"])) // 4 for b in blocks)
        day = time.strftime("%Y-%m-%d", time.localtime(blocks[0]["at"]))
        print(f"\n{day} ride {ride + 1}, {clock(blocks[0]['at'])}, {seconds // 60} min of samples")
        steps = sum(b & 15 for block in blocks for b in base64.b64decode(block["d"])[3::4])
        heights = [
            block["p"] + d
            for block in blocks if block["p"] > 0
            for (d,) in (struct.unpack(">h", x) for x in chunks(base64.b64decode(block["d"])))
            if d != -32768
        ]
        if heights:
            print(f"  steps {steps}, height range {(max(heights) - min(heights)) / 12:.0f} m by pressure")
        felt = [e[0] for e in events if e[1] == STOP_FELT]
        for at, code, value in events:
            if code == AT_STOP and value >= 0:
                near = min((f - at for f in felt), key=abs, default=None)
                hit = near is not None and abs(near) <= NEAR_SECONDS
                known += 1
                found += hit
                print(f"  {clock(at)} stop {value + 1} for certain: " + (f"felt {near:+d} s" if hit else "NOT felt"))
            elif code == STOP_FELT:
                print(f"  {clock(at)} felt a stop")
            elif code == STOP_BY_TIME:
                print(f"  {clock(at)} left stop {value} by time or GPS")
            elif code == FLOOR_FELT:
                print(f"  {clock(at)} felt {value / 10:+.1f} m")
            elif code == STEP_MOVED:
                print(f"  {clock(at)} walker moved to step {value + 1}")
    if known:
        print(f"\nFelt {found} of {known} stops known for certain ({100 * found // known} %); trust it from 90 %.")
    else:
        print('\nNo stop known for certain: use "We are at..." on the watch while riding.')


def chunks(data):
    return (data[i:i + 2] for i in range(0, len(data) - 3, 4))


if __name__ == "__main__":
    main()
