#!/usr/bin/env bash
# install-watch.sh PRG - copy the built watch app to a Garmin watch connected by USB.
#
# The Forerunner 255 connects as an MTP device. GNOME's gvfs mounts it under
# /run/user/$UID/gvfs when it is opened in Files; this script mounts it with gio
# if needed, then copies PRG into GARMIN/Apps. Unplug the watch afterwards and
# press START on the watch face and pick Wristnav from the list.
set -euo pipefail

[ $# -eq 1 ] || { echo "usage: install-watch.sh PRG" >&2; exit 2; }
PRG=$1
[ -f "$PRG" ] || { echo "install: $PRG not found; run make watch" >&2; exit 1; }
command -v gio >/dev/null || { echo "install: gio is missing. Install it with: sudo dnf install glib2 gvfs-mtp" >&2; exit 1; }

find_apps() {
    local d
    for d in "/run/user/$UID/gvfs"/mtp:host=*/*/GARMIN/Apps "/run/media/$USER"/*/GARMIN/Apps; do
        [ -d "$d" ] && { echo "$d"; return 0; }
    done
    return 1
}

if ! APPS=$(find_apps); then
    # Mount the first MTP device gio knows about; the watch is usually the only one.
    root=$(gio mount -li | sed -n 's/^ *activation_root=\(mtp:\/\/.*\)$/\1/p' | head -n1)
    if [ -n "$root" ]; then
        echo "install: mounting $root"
        gio mount "$root" || true
    fi
    APPS=$(find_apps) || {
        echo "install: no Garmin watch found. Connect it with USB, unlock it, open it in Files, and run make install-watch again." >&2
        echo "Or copy $PRG into GARMIN/Apps on the watch by hand." >&2
        exit 1
    }
fi

# gvfs's FUSE view of an MTP device cannot create files ("Operation not
# supported"), so copy through gio with the device's mtp:// URI instead.
MTP_PREFIX="/run/user/$UID/gvfs/mtp:host="
case $APPS in
    "$MTP_PREFIX"*) gio copy "$PRG" "mtp://${APPS#"$MTP_PREFIX"}/" ;;
    *) cp "$PRG" "$APPS/" ;;
esac
sync
cmp -s "$PRG" "$APPS/$(basename "$PRG")" || { echo "install: the copy on the watch differs from $PRG" >&2; exit 1; }
echo "install: copied $(basename "$PRG") to $APPS"
