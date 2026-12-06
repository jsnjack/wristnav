#!/bin/bash
# Container entrypoint: start Xvfb, then the Connect IQ simulator.
# Expects CIQ_SDK (SDK dir inside the container) and LOGDIR (writable dir).
# The container lives as long as the simulator process does.
set -u

: "${CIQ_SDK:?CIQ_SDK must point at the Connect IQ SDK directory}"
: "${LOGDIR:=/tmp/ciq-logs}"
: "${SCREEN_GEOMETRY:=1024x1024x24}"
export DISPLAY="${DISPLAY:-:99}"
mkdir -p "$LOGDIR"

# The simulator restores its window position from simulator.ini. ~/.Garmin
# is an overlay mount (changes are thrown away), so pin the window to the
# top-left corner of the virtual screen without touching the host file.
ini="$HOME/.Garmin/ConnectIQ/simulator.ini"
if [ -w "$(dirname "$ini")" ]; then
    {
        echo "WindowX=0"
        echo "WindowY=0"
        [ -f "$ini" ] && grep -vE '^Window(X|Y)=' "$ini"
    } > "$ini.new" && mv "$ini.new" "$ini"
fi

Xvfb "$DISPLAY" -screen 0 "$SCREEN_GEOMETRY" -nolisten tcp \
    >"$LOGDIR/xvfb.log" 2>&1 &
for _ in $(seq 1 100); do
    xdpyinfo >/dev/null 2>&1 && break
    sleep 0.1
done
if ! xdpyinfo >/dev/null 2>&1; then
    echo "Xvfb did not start" >&2
    cat "$LOGDIR/xvfb.log" >&2
    exit 1
fi

# A private session bus keeps GTK/libsecret from waiting on D-Bus timeouts.
exec dbus-run-session -- "$CIQ_SDK/bin/simulator" >"$LOGDIR/simulator.log" 2>&1
