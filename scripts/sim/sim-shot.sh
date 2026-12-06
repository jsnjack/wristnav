#!/usr/bin/env bash
# Run a compiled Connect IQ watch face in the headless simulator container
# and save screenshots of the watch display.
#
#   sim-shot.sh PRG OUTDIR [COUNT] [INTERVAL_SECONDS]
#
# Writes to OUTDIR:
#   shot-HHMMSS.png  COUNT screenshots, INTERVAL seconds apart, cropped to the
#                    display (260x260 on fr255); HHMMSS = host time at capture
#   full.png         the whole simulator window, for debugging
#   sim.log          monkeydo output: the app's System.println lines and any
#                    crash stack ("Error: ...", "Unhandled Exception")
#   simulator.log    the simulator process's own stdout/stderr
#
# Exit status: 0 ok, 1 app crash / monkeydo failure / timeout, 2 usage error.
#
# Environment overrides:
#   CIQ_SDK         SDK dir (default: newest ~/.Garmin/ConnectIQ/Sdks/connectiq-sdk-lin-8.4.0-*)
#   CIQ_DEVICE      device id (default fr255)
#   CIQ_IMAGE       container image (default localhost/ciq-sim:8.4.0; built from
#                   the Containerfile next to this script if missing)
#   READY_TIMEOUT   seconds to wait for the simulator to listen (default 30)
#   RENDER_TIMEOUT  seconds to wait for the face to appear after monkeydo (default 60)
#   SETTLE_SECONDS  extra wait after the face first appears (default 1)
#   CHROME_X/Y      window chrome left of/above the device image (default 1/26)
set -euo pipefail

usage() {
    sed -n '2,/^set -euo/{/^set -euo/d;s/^# \{0,1\}//;p}' "$0" >&2
    exit 2
}
# Under scripts/headless-gui.sh the session bus is private and has no systemd, so
# podman must manage cgroups itself instead of asking systemd over D-Bus.
podman() { command podman --cgroup-manager=cgroupfs "$@"; }
die() { echo "sim-shot: $*" >&2; exit 1; }

[ $# -ge 2 ] && [ $# -le 4 ] || usage
PRG=$1
OUTDIR=$2
COUNT=${3:-1}
INTERVAL=${4:-4}
[[ $COUNT =~ ^[1-9][0-9]*$ ]] || { echo "COUNT must be a positive integer" >&2; usage; }
[[ $INTERVAL =~ ^[0-9]+([.][0-9]+)?$ ]] || { echo "INTERVAL must be a number of seconds" >&2; usage; }
[ -f "$PRG" ] || die "PRG not found: $PRG"

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
IMAGE=${CIQ_IMAGE:-localhost/ciq-sim:8.4.0}
DEVICE=${CIQ_DEVICE:-fr255}
READY_TIMEOUT=${READY_TIMEOUT:-30}
RENDER_TIMEOUT=${RENDER_TIMEOUT:-60}
SETTLE_SECONDS=${SETTLE_SECONDS:-1}
GARMIN_DIR=$HOME/.Garmin
if [ -z "${CIQ_SDK:-}" ]; then
    CIQ_SDK=$(ls -d "$GARMIN_DIR"/ConnectIQ/Sdks/connectiq-sdk-lin-8.4.0-* 2>/dev/null | sort | tail -n1 || true)
fi
[ -n "$CIQ_SDK" ] && [ -x "$CIQ_SDK/bin/simulator" ] || die "SDK not found; set CIQ_SDK"
DEVICE_JSON=$GARMIN_DIR/ConnectIQ/Devices/$DEVICE/simulator.json
[ -f "$DEVICE_JSON" ] || die "device files not found: $DEVICE_JSON"

# Where the display sits inside the simulator window: the device's own
# display.location from simulator.json, plus the window chrome above and left
# of the device image (1 px frame, 25 px GTK menu bar + 1 px). The chrome size
# was measured for this image's GTK theme and font; override with CHROME_X/Y.
CHROME_X=${CHROME_X:-1}
CHROME_Y=${CHROME_Y:-26}
read -r DISP_X DISP_Y DISP_W DISP_H < <(python3 -c '
import json, sys
loc = json.load(open(sys.argv[1]))["display"]["location"]
print(loc["x"], loc["y"], loc["width"], loc["height"])' "$DEVICE_JSON")

mkdir -p "$OUTDIR"
OUTDIR=$(cd "$OUTDIR" && pwd)
PRG_ABS=$(cd "$(dirname "$PRG")" && pwd)/$(basename "$PRG")
PRG_DIR=$(dirname "$PRG_ABS")
PRG_NAME=$(basename "$PRG_ABS")

if ! podman image exists "$IMAGE"; then
    echo "sim-shot: building $IMAGE from $SCRIPT_DIR/Containerfile" >&2
    podman build -t "$IMAGE" -f "$SCRIPT_DIR/Containerfile" "$SCRIPT_DIR" >&2
fi

NAME=ciq-sim-$$-$RANDOM
LOGDIR=$(mktemp -d "${TMPDIR:-/tmp}/ciq-sim-logs.XXXXXX")
CONTAINER_STARTED=0

collect_logs() {
    [ -f "$LOGDIR/monkeydo.log" ] && cp "$LOGDIR/monkeydo.log" "$OUTDIR/sim.log"
    [ -f "$LOGDIR/simulator.log" ] && cp "$LOGDIR/simulator.log" "$OUTDIR/simulator.log"
    return 0
}
cleanup() {
    local rc=$?
    if [ "$CONTAINER_STARTED" = 1 ]; then
        podman rm -f -t 0 "$NAME" >/dev/null 2>&1 || true
    fi
    collect_logs
    rm -rf "$LOGDIR"
    exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

in_sim() { podman exec "$NAME" "$@"; }

container_alive() {
    [ "$(podman inspect -f '{{.State.Running}}' "$NAME" 2>/dev/null)" = true ]
}

# Print the error, the app output and the simulator log, then exit 1.
fail() {
    echo "sim-shot: ERROR: $*" >&2
    if container_alive && [ -n "${WIN_ID:-}" ]; then
        in_sim import -window "$WIN_ID" png:- >"$OUTDIR/full.png" 2>/dev/null || true
    fi
    echo "----- app output (monkeydo, saved as $OUTDIR/sim.log) -----" >&2
    cat "$LOGDIR/monkeydo.log" >&2 2>/dev/null || echo "(none)" >&2
    echo "----- simulator log (saved as $OUTDIR/simulator.log) -----" >&2
    tail -n 50 "$LOGDIR/simulator.log" >&2 2>/dev/null || echo "(none)" >&2
    exit 1
}

# monkeydo keeps running while the app is alive; it prints the crash stack
# ("Error: ...", "Stack:", "Encountered an app crash.") and exits with status
# 2 when the app crashes, and exits non-zero when the push fails. A bare
# "Error:" line is not treated as a crash: the app may println one itself.
check_app() {
    container_alive || fail "simulator container exited unexpectedly"
    if [ -f "$LOGDIR/monkeydo.rc" ]; then
        fail "monkeydo exited with status $(cat "$LOGDIR/monkeydo.rc") (push failed or app crashed)"
    fi
    if grep -qE 'Unhandled Exception|Encountered an app crash' "$LOGDIR/monkeydo.log" 2>/dev/null; then
        fail "app crashed"
    fi
}

SDK_MOUNT=()
case "$CIQ_SDK/" in
    "$GARMIN_DIR"/*) ;;
    *) SDK_MOUNT=(-v "$CIQ_SDK:$CIQ_SDK:ro") ;;
esac

t_start=$(date +%s.%N)

# ~/.Garmin is an overlay mount (:O): the simulator can write to it (it
# rewrites simulator.ini), but the writes are discarded when the container
# stops, so the host copy stays untouched. --network=none: the simulator's
# TCP port 1234 stays inside the container, so runs can go in parallel.
podman run -d --rm --init \
    --name "$NAME" \
    --network=none \
    --userns=keep-id \
    --security-opt label=disable \
    --tz=local \
    -e HOME="$HOME" \
    -e DISPLAY=:99 \
    -e CIQ_SDK="$CIQ_SDK" \
    -e LOGDIR=/work/logs \
    -v "$GARMIN_DIR:$GARMIN_DIR:O" \
    "${SDK_MOUNT[@]}" \
    -v "$PRG_DIR:/work/prg:ro" \
    -v "$LOGDIR:/work/logs" \
    "$IMAGE" >/dev/null
CONTAINER_STARTED=1

# Ready = the simulator listens on its shell port.
deadline=$(( $(date +%s) + READY_TIMEOUT ))
until in_sim ss -Hltn 'sport = :1234' 2>/dev/null | grep -q .; do
    container_alive || fail "simulator exited during startup"
    [ "$(date +%s)" -lt "$deadline" ] || fail "simulator not listening on port 1234 after ${READY_TIMEOUT}s"
    sleep 0.2
done

WIN_ID=$(in_sim xdotool search --onlyvisible --name '^CIQ Simulator$' 2>/dev/null | head -n1 || true)
[ -n "$WIN_ID" ] || fail "simulator window not found"

# SIM_TEST=1: run the PRG's unit tests (built with monkeyc --unit-test) instead of
# taking screenshots; the exit status says whether every test passed.
if [ "${SIM_TEST:-0}" = 1 ]; then
    rc=0
    podman exec "$NAME" "$CIQ_SDK/bin/monkeydo" "/work/prg/$PRG_NAME" "$DEVICE" -t >"$LOGDIR/monkeydo.log" 2>&1 || rc=$?
    cat "$LOGDIR/monkeydo.log"
    # monkeydo exits 1 after a test run even when every test passed, so the
    # summary line decides.
    if ! grep -qE '^PASSED \(passed=[0-9]+, failed=0, errors=0\)' "$LOGDIR/monkeydo.log"; then
        echo "sim-shot: unit tests failed (monkeydo status $rc)" >&2
        exit 1
    fi
    exit 0
fi

crop_hash() {
    in_sim bash -c "import -window root -crop ${DISP_W}x${DISP_H}+${CROP_X}+${CROP_Y} +repage rgb:- | md5sum"
}
window_origin() {
    local X=0 Y=0
    eval "$(in_sim xdotool getwindowgeometry --shell "$WIN_ID" | grep -E '^[XY]=[0-9-]+$')"
    CROP_X=$(( X + CHROME_X + DISP_X ))
    CROP_Y=$(( Y + CHROME_Y + DISP_Y ))
}
window_origin
# The display area before the app loads: an empty grey panel.
baseline=$(crop_hash)

podman exec -d "$NAME" bash -c '"$1" "$2" "$3" >/work/logs/monkeydo.log 2>&1; echo $? >/work/logs/monkeydo.rc' \
    _ "$CIQ_SDK/bin/monkeydo" "/work/prg/$PRG_NAME" "$DEVICE" >/dev/null

# The face has rendered when the display area differs from the empty panel
# and is the same in two grabs in a row. A face that redraws differently on
# every grab (animation) is accepted 3 s after it first appeared.
deadline=$(( $(date +%s) + RENDER_TIMEOUT ))
prev=
first_seen=
while :; do
    check_app
    cur=$(crop_hash)
    if [ "$cur" != "$baseline" ]; then
        [ -n "$first_seen" ] || first_seen=$(date +%s)
        [ "$cur" = "$prev" ] && break
        [ "$(date +%s)" -ge $(( first_seen + 3 )) ] && break
    fi
    prev=$cur
    [ "$(date +%s)" -lt "$deadline" ] || fail "face did not render within ${RENDER_TIMEOUT}s"
    sleep 0.3
done
sleep "$SETTLE_SECONDS"
check_app
window_origin
t_ready=$(date +%s.%N)

grab_shot() {
    local name=$1
    if ! in_sim import -window root -crop "${DISP_W}x${DISP_H}+${CROP_X}+${CROP_Y}" +repage png:- >"$name.tmp" \
        || [ ! -s "$name.tmp" ]; then
        rm -f "$name.tmp"
        fail "screenshot failed"
    fi
    mv "$name.tmp" "$name"
}

declare -A used=()
t_first=$(date +%s.%N)
for (( i = 0; i < COUNT; i++ )); do
    if (( i > 0 )); then
        # Schedule against the first shot so the interval does not drift.
        wait_s=$(python3 -c 'import sys,time; print(max(0.0, float(sys.argv[1]) + float(sys.argv[2]) * int(sys.argv[3]) - time.time()))' \
            "$t_first" "$INTERVAL" "$i")
        sleep "$wait_s"
    fi
    check_app
    stamp=$(date +%H%M%S)
    base=shot-$stamp
    n=1
    while [ -n "${used[$base]:-}" ]; do n=$(( n + 1 )); base=shot-$stamp-$n; done
    used[$base]=1
    grab_shot "$OUTDIR/$base.png"
    echo "$OUTDIR/$base.png"
    if (( i == 0 )); then
        in_sim import -window "$WIN_ID" png:- >"$OUTDIR/full.png" || fail "full screenshot failed"
    fi
done
check_app

t_end=$(date +%s.%N)
python3 -c 'import sys; s,r,e=map(float,sys.argv[1:]); print("sim-shot: face rendered after %.1fs, total %.1fs" % (r-s, e-s), file=sys.stderr)' \
    "$t_start" "$t_ready" "$t_end"
