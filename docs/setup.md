# Setting up a development machine

This file sets up a machine so that `make check` passes: the Connect IQ SDK
and its device files, the signing keys, the simulator container, the Android
SDK and the tools around them. It is written for an agent or a person
starting on a new machine, and it records how the first machine got its
environment.

The watchface repository has the same setup without Android
([its docs/setup.md](https://github.com/jsnjack/watchface/blob/master/docs/setup.md)).
Both use the same SDK, device files, signing key and simulator image, so a
machine set up for one needs only the Android part for the other.

## What the build needs

| Piece | Used by | Where a new machine gets it |
|-------|---------|-----------------------------|
| x86_64 Linux, Fedora | everything | the commands below use `dnf`; the first machine runs Fedora 45 |
| Connect IQ SDK **9.3.1** | `monkeyc`, the simulator | a public zip from Garmin (step 2) |
| fr255 device files and fonts | `monkeyc`, the simulator | pc-system (step 3); Garmin hands them out only after a Garmin login |
| fr265 device files and fonts | `make check-265`, `make release` | pc-system (step 3, "The Forerunner 265") |
| `developer_key` | signs every PRG | pc-system, encrypted (step 3) |
| `~/.android/debug.keystore` | signs every APK | pc-system, encrypted (step 3) |
| Android SDK licence | Gradle's SDK downloads | pc-system (step 3) |
| Android SDK, platform-tools | the APK | the Android CLI (step 4) |
| JDK 25, platform 37, build tools 37.0.0 | the APK | Gradle downloads them on the first build |
| `localhost/ciq-sim:9.3.1` image | the simulator | built from `scripts/sim/Containerfile` (step 5) |
| Java 17 or later, Xvfb, D-Bus, Podman | `monkeyc`, Gradle, `scripts/headless-gui.sh` | `dnf` (step 1) |
| `monova`, `grm`, `gh` | `make release` only | not needed for `make check` |

pc-system is the user's private repository of dotfiles and encrypted
credentials (`git@github.com:jsnjack/pc-system.git`, cloned to
`~/workspace/pc-system`). Its `pcs` tool copies files from it to the machine.

## How the first machine got its environment

Most of it was there before Wristnav existed:

- The user installed Garmin's SDK Manager (in `/opt/garmin`, since removed),
  logged in with a Garmin account, and on 2026-01-18 downloaded SDK 8.4.0 and
  the Forerunner 255 device files into `~/.Garmin/ConnectIQ` and created
  `~/workspace/watchface/developer_key`. The agents that built the watchface
  and Wristnav found these in place and never installed them.
- `~/Android/Sdk` came from the Wallet and Weather apps, with the SDK licence
  accepted in 2021. On Wristnav's first build Gradle downloaded JDK 25,
  platform 37 and build tools 37.0.0 by itself.
- `~/.android/debug.keystore` is the personal key that also signs Wallet and
  Weather (README.md, "Versions and signing").

On 2026-12-07 the device files, the fonts, the Android licence and the
Connect IQ key went into pc-system next to the Android key, so that a new
machine gets everything without the SDK Manager and without copying files
by hand.

The agents built only the simulator container, on 2026-12-06 for the
watchface, and Wristnav copied it. They needed it because the SDK's simulator
did not start on Fedora: 8.4.0 linked WebKitGTK 4.0, which Fedora 45 no longer
ships, and 9.3.1 (since 2027-01-02) still links `libjpeg.so.8`. The container is
Ubuntu 24.04, which has the libraries 9.3.1 needs; the SDK and device files are
mounted into it, not copied. Two more problems came
up on the way:

- Xvfb on the host with the simulator in the container timed out, so Xvfb
  runs inside the container (`scripts/sim/entrypoint.sh`).
- Podman under `scripts/headless-gui.sh` failed with
  `crun: sd-bus call: org.freedesktop.systemd1 ... No route to host`, because
  the wrapper's private D-Bus has no systemd. `sim-shot.sh` therefore runs
  Podman with `--cgroup-manager=cgroupfs`, and the Makefile sets
  `HEADLESS_SHARE_RUNTIME=1` so rootless Podman finds its runtime directory.

## Setting up a new machine

Run the steps in order; each ends with a check. Clone the repositories into
`~/workspace` first. The signing key goes into the watchface checkout in
step 3, and `git clone` refuses a folder that already exists:

```bash
mkdir -p ~/workspace && cd ~/workspace
git clone git@github.com:jsnjack/wristnav.git
git clone git@github.com:jsnjack/watchface.git
git clone git@github.com:jsnjack/pc-system.git    # skip if it is already there
```

### 1. System packages

A person runs this, because it needs `sudo`:

```bash
sudo dnf install make git curl unzip openssl gnupg2 java-25-openjdk-headless \
    podman xorg-x11-server-Xvfb dbus-daemon python3 android-tools glib2 gvfs-mtp
```

Rootless Podman needs a range of user ids for the current user. Fedora adds
one when it creates the user; add it if this prints nothing:

```bash
grep "^$USER:" /etc/subuid
# if empty:
sudo usermod --add-subuids 100000-165535 --add-subgids 100000-165535 "$USER"
podman system migrate
```

Check: `java -version` prints 17 or later, and
`podman info --format '{{.Host.Security.Rootless}}'` prints `true`.

### 2. Connect IQ SDK 9.3.1

Download it from Garmin. The zip has no top-level folder, so unpack it into
one:

```bash
V=connectiq-sdk-lin-9.3.1-2026-12-07-7ab200325
mkdir -p ~/.Garmin/ConnectIQ/Sdks/$V && cd ~/.Garmin/ConnectIQ/Sdks/$V
curl -fLO https://developer.garmin.com/downloads/connect-iq/sdks/$V.zip
unzip -q $V.zip && rm $V.zip
```

Install exactly this version. The Makefile builds with 9.3.1, and
`scripts/sim/sim-shot.sh` and the image accept only 9.3.1, Garmin's
newest on 2027-01-02. `make SDK=/path/to/connectiq-sdk` chooses another
SDK for the build only.

Check: `ls ~/.Garmin/ConnectIQ/Sdks/$V/bin/monkeyc ~/.Garmin/ConnectIQ/Sdks/$V/bin/simulator`.

### 3. Keys, device files and the Android licence from pc-system

Unpack the device files, then apply the keys and the licence:

```bash
cd ~/workspace/pc-system && git pull
tar -C ~ -xzf garmin/connectiq-fr255.tar.gz
./pcs apply --yes workspace/watchface/developer_key .android/debug.keystore \
    Android/Sdk/licenses/android-sdk-license
```

The archive holds the fr255 device files and the Latin fonts the simulator
draws with (91 files) and unpacks them into `~/.Garmin/ConnectIQ`. Garmin's
Chinese, Japanese and Korean fonts are left out, because neither app shows
that text. `pcs apply` writes the Android SDK licence into
`~/Android/Sdk/licenses` and the two keys, decrypted, with mode 600.
gpg asks for the pc-system passphrase in a desktop window; a person types
it. `pcs` backs up any file it replaces under `~/.pcs-backups`, and it sets
the folders that hold the keys (`~/workspace/watchface` and `~/.android`) to
mode 700.

Check:

```bash
ls ~/.Garmin/ConnectIQ/Devices/fr255/simulator.json ~/Android/Sdk/licenses/android-sdk-license
ls -l ~/workspace/watchface/developer_key ~/.android/debug.keystore   # both -rw-------
make -C ~/workspace/wristnav need-sdk need-key && echo ok
```

Without pc-system, a person installs the SDK Manager from
https://developer.garmin.com/connect-iq/sdk/, logs in and downloads the
Forerunner 255; it is a GTK program and may not start on Fedora for the same
missing-library reason as the simulator. A new `developer_key` (README.md
has the command) builds and runs, but releases are signed with the first
machine's key. A new `debug.keystore`, which Gradle creates when none
exists, makes APKs that cannot update the app on the phone, and
`make release-apk` refuses them.

#### The Forerunner 265

The main build is for the Forerunner 255. `make check-265`,
`make screenshots-265` and `make release` also build the same app for the
Forerunner 265 and need its device files:

```bash
tar -C ~ -xzf ~/workspace/pc-system/garmin/connectiq-fr265.tar.gz
```

They came from Garmin's SDK Manager, in which a person logs in and downloads
devices. Its version of November 2026 needs WebKitGTK 4.1 and `libjpeg.so.8`,
so on Fedora it runs only in a container, such as Ubuntu 24.04.

### 4. Android SDK

Install Google's Android CLI and platform-tools. The licence from step 3
lets the CLI and Gradle install SDK packages; Gradle then installs the
pinned platform and build tools by itself on the first build.

```bash
mkdir -p ~/.local/bin
curl -fL -o ~/.local/bin/android \
    https://dl.google.com/android/cli/latest/linux_x86_64/android-cli
chmod +x ~/.local/bin/android
android --no-metrics --sdk="$HOME/Android/Sdk" sdk install platform-tools
echo "sdk.dir=$HOME/Android/Sdk" > ~/workspace/wristnav/android/local.properties
```

If the CLI still shows the SDK terms, a person must accept them. The CLI does
not fall back to IPv4; on a network with broken IPv6, download it with
`curl -4`.

Check: `ls ~/Android/Sdk/platform-tools/adb` and
`cat ~/workspace/wristnav/android/local.properties`.

### 5. The simulator image

`sim-shot.sh` builds the image on first use, but inside the headless wrapper
its errors are hard to read. Build it once by hand (a few minutes, about
800 MB, from docker.io and the Ubuntu mirrors):

```bash
cd ~/workspace/wristnav
podman build -t localhost/ciq-sim:9.3.1 -f scripts/sim/Containerfile scripts/sim
```

The watchface repository has its own image, `localhost/ciq-sim:8.4.0`, for
SDK 8.4.0.

Check: `make test-watch` ends with `PASSED (passed=29, failed=0, errors=0)`
(the count grows as tests are added). It takes about 15 seconds on the first
machine.

### 6. The full check

```bash
make check
```

The first run downloads Gradle 9.8.1, JDK 25, the Android platform and build
tools and every library, up to 2 GB into `~/.gradle` and `~/Android/Sdk`,
and takes several minutes. Later runs reuse them. Gradle's heap is 2 GB
(`android/gradle.properties`); with the Kotlin daemon the build wants about
4 GB of free memory.

`make install` and `make install-watch` need the phone (adb) and the watch
(USB) and are not part of the check. `make release` also needs `monova`,
`grm` and a logged-in `gh`; its preflight prints how to install each.

## Agents and sandboxes

The first `make check` needs the network (Gradle, Google's Maven, foojay for
the JDK, docker.io and Ubuntu for the image), writes outside the repository
(`~/.gradle`, `~/Android/Sdk`, `~/.local/share/containers`, `/tmp`) and
starts rootless Podman containers, which use `$XDG_RUNTIME_DIR`. An agent in
a sandbox that blocks any of these fails in ways that look like a broken
setup: Gradle hangs downloading, Podman cannot create its storage, or the
simulator never starts. Run these commands outside the sandbox, or allow the
network and those paths. Leave `sudo` and the gpg passphrase to the person.

## When something fails

| Message | Cause | Fix |
|---------|-------|-----|
| `The fr265 device files are missing` | only the 265 build needs them | step 3, "The Forerunner 265" |
| `Connect IQ SDK 9.3.1 not found under ~/.Garmin/ConnectIQ/Sdks` | no SDK, or another version | step 2 |
| `The fr255 device files are missing from ~/.Garmin/ConnectIQ/Devices` | the archive from pc-system is not unpacked | step 3 |
| `sim-shot: SDK not found; set CIQ_SDK` | an SDK is installed, but not 9.3.1 | step 2 |
| `…/watchface/developer_key is missing` | key not applied, or the watchface checkout is elsewhere | step 3, or `make CIQ_KEY=/path/to/developer_key` |
| `pcs: '…' is not a managed target or skill`, or no `garmin/connectiq-fr255.tar.gz` | pc-system is older than 2026-12-07 | `git pull` in pc-system |
| `pcs apply` reports a gpg error for one of the keys | wrong passphrase, or the prompt was closed | run step 3 again and type the pc-system passphrase |
| `monkeyc needs Java` | no Java | step 1 |
| `libjpeg.so.8: cannot open shared object file` | the simulator was started on the host | use `make test-watch` or `make screenshots`; never run `bin/simulator` or `monkeydo` directly |
| `crun: sd-bus call: … No route to host` | Podman ran under the headless wrapper without `--cgroup-manager=cgroupfs` | go through `sim-shot.sh`, which adds it |
| `headless-gui: xvfb-run is not installed` | Xvfb or D-Bus missing | step 1 |
| `cannot find mappings for user`, `newuidmap` errors | no subordinate user ids | step 1 |
| `simulator not listening on port 1234 after 30s`, `face did not render within 60s` | a slow first start | `READY_TIMEOUT=120 RENDER_TIMEOUT=180 make test-watch` |
| `monkeydo -t` exits 1 although every test passed | Garmin's tool always does | judge by the `PASSED (… failed=0, errors=0)` line, as `sim-shot.sh` does |
| the unit test run hangs until the timeout | the app transmitted, and the simulator opened its "There is no data connection" dialog | keep `controller.start()` skipped in test builds (AGENTS.md, "Traps") |
| screenshots show the wrong part of the window | another GTK theme or font in the image | measure the window chrome in `bin/shots/full.png` and set `CHROME_X` and `CHROME_Y` (`sim-shot.sh` header) |
| `Set up the Android SDK with: android --sdk=…` | no SDK licence, or no `android/local.properties` | steps 3 and 4 |
| Gradle hangs or fails while downloading a JDK or libraries | no network in the sandbox | see "Agents and sandboxes" |
| the phone refuses to install the APK over the old app | the APK was signed with a new `debug.keystore` | apply the keystore from pc-system (step 3) and rebuild |

`sim-shot.sh` saves the simulator's own log as `simulator.log` and the app's
output as `sim.log` in its output folder (`bin/test-run` for the tests); read
both when the simulator fails.
