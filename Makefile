# Wristnav: street-view walking navigation on a Garmin Forerunner 255 (watch/)
# with an Android companion app that plans the routes (android/).
# `make check` is the validation gate: vet -> build -> test -> lint -> AGENTS.md size.

SHELL       := /bin/bash
.SHELLFLAGS := -eo pipefail -c

APP      := wristnav
VERSION  := 0.0.0
MONOVA   := $(shell which monova 2> /dev/null)
DEVICE   := fr255
# The side build for the Forerunner 265: the same app, drawn larger (docs/setup.md).
DEVICE_265 := fr265
# The Connect IQ developer key that signs every PRG. It is private and lives
# outside this repository; the watchface repository's key works.
CIQ_KEY  ?= $(HOME)/workspace/watchface/developer_key
# The simulator image and sim-shot.sh accept only SDK 9.3.1, so the build uses
# the same version; SDK=/path/to/connectiq-sdk chooses another (docs/setup.md).
SDK      ?= $(lastword $(sort $(wildcard $(HOME)/.Garmin/ConnectIQ/Sdks/connectiq-sdk-lin-9.3.1-*)))
MONKEYC  := $(SDK)/bin/monkeyc
# -l 3: strict type checking; -w: print compiler warnings, which `make lint` turns into failures.
MCFLAGS   = -d $(DEVICE) -y $(CIQ_KEY) -l 3 -w
AGENTS_MAX_BYTES := 30000

PRG      := bin/$(APP).prg
DEMO_PRG := bin/$(APP)-demo.prg
TEST_PRG := bin/$(APP)-test.prg
PRG_265  := bin/$(APP)-fr265.prg
DEMO_265 := bin/$(APP)-fr265-demo.prg
TEST_265 := bin/$(APP)-fr265-test.prg
APK      := bin/$(APP).apk
SHOTS    := bin/shots
SHOTS_265 := bin/shots-fr265
PHONE_SHOTS := $(CURDIR)/bin/phone-shots
ROUTE_REPORT := $(CURDIR)/bin/route-check/report.md
PHONE_MAPS := $(CURDIR)/bin/phone-maps
WATCH_SRC = $(shell find watch -type f)
WATCH_VERSION := bin/version/version.xml
# Identify local rebuilds of the same version in GPS diagnostics.
WATCH_ID = $(shell find watch -type f ! -path '*/test/*' -print0 | LC_ALL=C sort -z | xargs -0 sha256sum | sha256sum | cut -c1-10)
PHONE_ID = $(shell find android/app/src/main android/app/build.gradle.kts -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum | sha256sum | cut -c1-10)
# The simulator runs in rootless Podman, which needs the desktop's runtime directory.
HEADLESS := HEADLESS_SHARE_RUNTIME=1 scripts/headless-gui.sh

# Every APK is signed with the personal key that wallet and weather use: the
# debug keystore, which also signs local debug builds, so they and releases
# update each other (AGENTS.md, "Signing"). Its password is Android's default.
KEYSTORE ?= $(HOME)/.android/debug.keystore
KEY_ALIAS := androiddebugkey
# SHA-256 of that key's certificate: a release signed with any other key is refused.
APP_CERT_SHA256 := 53d59cccec238bea3efb034a95734a69134d15b220330c2bab7ebedbb6613ebf
RELEASE_APK := android/app/build/outputs/apk/release/app-release-unsigned.apk
GITHUB_REPO := jsnjack/$(APP)
INSTALL_PAGE := jsnjack/android-apps

.NOTPARALLEL:
.PHONY: lock check vet build watch demo apk test test-watch test-android lint lint-android android-check \
        screenshots phone-screenshots phone-maps route-check install install-watch logs phone-log gps-log feel-log release-preflight release-apk release publish-apk \
        check-265 screenshots-265 \
        agents-size standards clean version need-sdk need-key need-265 need-podman

check: vet build test lint agents-size
	@echo "==> make check: all green"

version:
ifdef MONOVA
override VERSION = $(shell monova 2> /dev/null || echo 0.0.0)
else
	$(info Install monova with: grm install jsnjack/monova)
endif

# Strict type check of the watch app with its tests; the result is the PRG `make test-watch` runs.
vet: $(TEST_PRG)

build: watch demo apk

watch: $(PRG)

demo: $(DEMO_PRG)

# The watch app's version, monova's like the APK's, as a string resource the
# jungles read from bin/version: the watch shows it and sends it in its hello,
# and the phone warns when it differs from its own (docs/protocol.md). The
# file changes with the release version or watch sources.
$(WATCH_VERSION): version
	@mkdir -p $(@D)
	@printf '<resources>\n    <strings>\n        <string id="AppVersion">%s</string>\n        <string id="BuildId">%s</string>\n    </strings>\n</resources>\n' '$(VERSION)' '$(WATCH_ID)' > $@.tmp
	@if cmp -s $@.tmp $@; then rm $@.tmp; else mv $@.tmp $@; fi

$(PRG): $(WATCH_SRC) $(WATCH_VERSION) | need-sdk need-key
	@mkdir -p bin
	$(MONKEYC) $(MCFLAGS) -f watch/monkey.jungle -o $@ 2>&1 | tee bin/$(APP).log

$(DEMO_PRG): $(WATCH_SRC) $(WATCH_VERSION) | need-sdk need-key
	@mkdir -p bin
	$(MONKEYC) $(MCFLAGS) -f watch/demo.jungle -o $@ 2>&1 | tee bin/$(APP)-demo.log

$(TEST_PRG): $(WATCH_SRC) $(WATCH_VERSION) | need-sdk need-key
	@mkdir -p bin
	$(MONKEYC) $(MCFLAGS) -t -f watch/monkey.jungle -o $@ 2>&1 | tee bin/$(APP)-test.log

# The Forerunner 265 has its own manifest and jungles, so nothing above needs
# its device files. make release builds and tests it; check-265 does so alone.
$(PRG_265) $(DEMO_265) $(TEST_265): private DEVICE = $(DEVICE_265)

$(PRG_265): $(WATCH_SRC) $(WATCH_VERSION) | need-sdk need-key need-265
	@mkdir -p bin
	$(MONKEYC) $(MCFLAGS) -f watch/fr265.jungle -o $@ 2>&1 | tee bin/$(APP)-fr265.log

$(DEMO_265): $(WATCH_SRC) $(WATCH_VERSION) | need-sdk need-key need-265
	@mkdir -p bin
	$(MONKEYC) $(MCFLAGS) -f watch/fr265-demo.jungle -o $@ 2>&1 | tee bin/$(APP)-fr265-demo.log

$(TEST_265): $(WATCH_SRC) $(WATCH_VERSION) | need-sdk need-key need-265
	@mkdir -p bin
	$(MONKEYC) $(MCFLAGS) -t -f watch/fr265.jungle -o $@ 2>&1 | tee bin/$(APP)-fr265-test.log

check-265: $(PRG_265) $(TEST_265) | need-podman
	@if grep -h '^WARNING' bin/$(APP)-fr265.log bin/$(APP)-fr265-test.log; then echo "check-265: fix the compiler warnings above"; exit 1; fi
	CIQ_DEVICE=$(DEVICE_265) SIM_TEST=1 $(HEADLESS) scripts/sim/sim-shot.sh $(TEST_265) bin/test-run-fr265

# Gradle runs the build on JDK 25 (android/gradle/gradle-daemon-jvm.properties),
# downloading it when missing, and installs the pinned SDK platform and build
# tools once the SDK licence is recorded.
ANDROID_GRADLE = set -e; \
	if [ -z "$$JAVA_HOME" ] && ! command -v java >/dev/null 2>&1; then \
	  echo "Install a Java runtime to start Gradle with: sudo dnf install java-25-openjdk-headless"; exit 1; \
	fi; \
	SDK=$${ANDROID_HOME:-$$(sed -n 's/^sdk.dir=//p' android/local.properties 2>/dev/null)}; \
	if [ ! -f "$$SDK/licenses/android-sdk-license" ]; then \
	  echo 'Set up the Android SDK with: android --sdk="$$HOME/Android/Sdk" sdk install platform-tools (see README.md)'; exit 1; \
	fi; \
	cd android && ./gradlew --quiet -PappVersion=$(VERSION) -PsourceId=$(PHONE_ID)

apk: version
	@$(ANDROID_GRADLE) :app:assembleDebug
	@mkdir -p bin
	cp android/app/build/outputs/apk/debug/app-debug.apk $(APK)

test: test-watch test-android

# Monkey C unit tests in the headless simulator container.
test-watch: $(TEST_PRG) | need-podman
	SIM_TEST=1 $(HEADLESS) scripts/sim/sim-shot.sh $(TEST_PRG) bin/test-run

test-android:
	@$(ANDROID_GRADLE) :app:testDebugUnitTest

lint: lint-android $(PRG) $(DEMO_PRG) $(TEST_PRG)
	@if grep -h '^WARNING' bin/*.log; then echo "lint: fix the compiler warnings above"; exit 1; fi

lint-android:
	@$(ANDROID_GRADLE) :app:lintDebug

android-check: apk test-android lint-android
	@echo "==> make android-check: all green"

# Writes the Gradle lockfiles again after a dependency or toolchain change.
# The dependency report covers configurations no build step resolves, and
# the build steps of android-check and release-apk cover the ones only a task
# resolves, such as androidApis (AGENTS.android.md, "Project and toolchain").
# The release build runs on its own, as in make release: in one run with
# lint, lint failed reading release sources that the build was rewriting.
lock:
	rm -f android/settings-gradle.lockfile android/buildscript-gradle.lockfile android/app/gradle.lockfile
	@$(ANDROID_GRADLE) --write-locks :app:dependencies :app:assembleDebug :app:testDebugUnitTest :app:lintDebug >/dev/null
	@$(ANDROID_GRADLE) --write-locks :app:assembleRelease >/dev/null

# The phone screens rendered on the JVM with made-up state (Robolectric and
# Roborazzi) into bin/phone-shots. MapLibre's renderer needs a device, so the
# map is a picture from bin/phone-maps, or a drawn stand-in for a view that
# make phone-maps has not rendered. Not part of make check.
phone-screenshots: version
	@rm -rf $(PHONE_SHOTS) && mkdir -p $(PHONE_SHOTS)
	@$(ANDROID_GRADLE) :app:testDebugUnitTest -Pscreenshots=$(PHONE_SHOTS) -Pmaps=$(PHONE_MAPS)
	@echo "==> phone screenshots in $(PHONE_SHOTS)"

# The real maps for the phone screenshots: the screenshot tests write each
# screen's map view to bin/phone-maps, scripts/phone-maps.mjs renders the
# views with MapLibre GL JS and OpenFreeMap in headless Chrome (network
# needed), and the screenshots are taken again with them.
phone-maps: phone-screenshots
	node scripts/phone-maps.mjs $(PHONE_MAPS)
	@$(MAKE) --no-print-directory phone-screenshots

# The app's BRouter profiles on 9 walks and 9 rides in Amsterdam against the
# live brouter.de (docs/routing.md, "Checking the profiles"): fails when a
# route grows longer, skips a ferry or leaves paths for busy roads. Needs the
# network; not part of make check. Report in bin/route-check/report.md.
route-check: version
	@rm -f $(ROUTE_REPORT)
	@$(ANDROID_GRADLE) :app:testDebugUnitTest -PliveRoutes=$(ROUTE_REPORT) || { cat $(ROUTE_REPORT) 2>/dev/null; exit 1; }
	@cat $(ROUTE_REPORT)

# Runs the demo build (a walk with a missed turn and a reroute, then a trip by
# public transport and a free walk) in the headless simulator: 69 screenshots, 5 seconds
# apart, in bin/shots.
screenshots: $(DEMO_PRG) | need-podman
	rm -rf $(SHOTS)
	$(HEADLESS) scripts/sim/sim-shot.sh $(DEMO_PRG) $(SHOTS) 69 5 >/dev/null
	@echo "==> screenshots in $(SHOTS)"

# The same on the Forerunner 265.
screenshots-265: $(DEMO_265) | need-podman
	rm -rf $(SHOTS_265)
	CIQ_DEVICE=$(DEVICE_265) $(HEADLESS) scripts/sim/sim-shot.sh $(DEMO_265) $(SHOTS_265) 69 5 >/dev/null
	@echo "==> screenshots in $(SHOTS_265)"

install: apk
	adb install -r $(APK)

install-watch: $(PRG)
	scripts/install-watch.sh $(PRG)

# Phone diagnostics: watch link status, failed sends and errors. Positions and keys are never logged.
logs:
	adb logcat -s Wristnav

# Everything the phone app logged in the last weeks, from its own file: the
# link to the watch, departures, requests, screen and crashes, with the lines
# of the watch (F) and positions (P) sorted in.
phone-log:
	@adb exec-out 'cd /sdcard/Android/data/io.github.jsnjack.wristnav/files && { cat phone.log.1 2>/dev/null; cat phone.log; }' | LC_ALL=C sort -s -k1,2

# What the watch felt in stations and aboard, compared with the real stops.
feel-log:
	@adb exec-out cat /sdcard/Android/data/io.github.jsnjack.wristnav/files/feel.log | python3 scripts/feel-log.py

# What GPS did on the last walks and rides, on the watch and the phone; the
# phone keeps it, so the watch need not be connected.
gps-log:
	@adb exec-out cat /sdcard/Android/data/io.github.jsnjack.wristnav/files/gps.log

release-preflight:
	@command -v grm >/dev/null 2>&1 || { echo "Install grm from https://github.com/jsnjack/grm"; exit 1; }
	@command -v monova >/dev/null 2>&1 || { echo "Install monova with: grm install jsnjack/monova"; exit 1; }
	@command -v gh >/dev/null 2>&1 || { echo "Install GitHub CLI with: sudo dnf install gh"; exit 1; }
	@gh auth status --hostname github.com >/dev/null
	@test -z "$$(git status --porcelain)" || { echo "Commit your changes and push master before make release."; exit 1; }
	@test "$$(git branch --show-current)" = master || { echo "Switch to master before make release."; exit 1; }
	@test "$$(git rev-parse HEAD)" = "$$(git ls-remote origin refs/heads/master | cut -f1)" || { echo "Push this commit to origin/master before make release."; exit 1; }

# The optimized, non-debuggable APK that releases publish, signed with the app key.
release-apk: version
	@test -f "$(KEYSTORE)" || { echo "Copy the keystore holding the personal app key (see README.md) to $(KEYSTORE)."; exit 1; }
	@$(ANDROID_GRADLE) :app:assembleRelease
	@mkdir -p bin/release
	set -e; \
	SDK=$${ANDROID_HOME:-$$(sed -n 's/^sdk.dir=//p' android/local.properties 2>/dev/null)}; \
	SIGNER=$$SDK/build-tools/37.0.0/apksigner; \
	"$$SIGNER" sign --ks $(KEYSTORE) --ks-pass pass:android --ks-key-alias $(KEY_ALIAS) \
	  --out bin/release/$(APP).apk $(RELEASE_APK); \
	"$$SIGNER" verify bin/release/$(APP).apk; \
	CERT=$$("$$SIGNER" verify --print-certs bin/release/$(APP).apk 2>/dev/null | sed -n 's/.*certificate SHA-256 digest: //p' | head -1); \
	if [ "$$CERT" != "$(APP_CERT_SHA256)" ]; then \
	  rm -f bin/release/$(APP).apk bin/release/$(APP).apk.idsig; \
	  echo "$(KEYSTORE) signs with certificate $$CERT, not the app key $(APP_CERT_SHA256)."; \
	  echo "Copy the keystore holding the app key from the machine that signed earlier releases to $(KEYSTORE)."; \
	  exit 1; \
	fi

# Publishes the pushed master commit: both gates, then the GitHub release with
# the signed APK and both watch PRGs, then the APK on the install page.
release: release-preflight check check-265 android-check release-apk
	$(MAKE) release-preflight
	cp $(PRG) bin/release/$(APP).prg
	cp $(PRG_265) bin/release/$(APP)-fr265.prg
	grm release $(GITHUB_REPO) -f bin/release/$(APP).apk -f bin/release/$(APP).prg -f bin/release/$(APP)-fr265.prg -t "v`monova`"
	$(MAKE) publish-apk

# Replaces the app's APK on the shared install page (the "apps" release of
# jsnjack/android-apps), labelled with the version. Run it again to retry.
publish-apk: release-preflight release-apk
	gh release upload apps "bin/release/$(APP).apk#$$(monova)" --clobber --repo $(INSTALL_PAGE)
	@echo "==> on the install page: https://jsnjack.github.io/android-apps/"

# Every agent session loads AGENTS.md whole, and Codex reads only its first
# 32 KiB: keep it under the limit (AGENTS.universal.md, "AGENTS.md size").
agents-size:
	@size=$$(wc -c < AGENTS.md); \
	if [ "$$size" -gt $(AGENTS_MAX_BYTES) ]; then \
	  echo "AGENTS.md is $$size bytes, over the $(AGENTS_MAX_BYTES)-byte limit: move detail to docs/ (AGENTS.universal.md, \"AGENTS.md size\")"; \
	  exit 1; \
	fi

standards:
	curl -fsSL https://raw.githubusercontent.com/jsnjack/standards/master/AGENTS.universal.md -o AGENTS.universal.md
	curl -fsSL https://raw.githubusercontent.com/jsnjack/standards/master/AGENTS.android.md -o AGENTS.android.md
	curl -fsSL https://raw.githubusercontent.com/jsnjack/standards/master/headless-gui.sh -o scripts/headless-gui.sh

clean:
	rm -rf bin android/app/build android/build

need-sdk:
	@if [ ! -x "$(MONKEYC)" ]; then \
	  echo "Connect IQ SDK 9.3.1 not found under ~/.Garmin/ConnectIQ/Sdks. Download it as docs/setup.md describes,"; \
	  echo "or set SDK=/path/to/connectiq-sdk"; \
	  exit 1; \
	fi
	@if [ ! -f "$(HOME)/.Garmin/ConnectIQ/Devices/$(DEVICE)/compiler.json" ]; then \
	  echo "The $(DEVICE) device files are missing from ~/.Garmin/ConnectIQ/Devices. Unpack them from pc-system as docs/setup.md describes."; \
	  exit 1; \
	fi
	@command -v java >/dev/null || { echo "monkeyc needs Java. Install it with: sudo dnf install java-21-openjdk"; exit 1; }

need-key:
	@if [ ! -f "$(CIQ_KEY)" ]; then \
	  echo "$(CIQ_KEY) is missing. Point CIQ_KEY at your Connect IQ developer key, or create one with:"; \
	  echo "  openssl genrsa -out developer_key.pem 4096 && openssl pkcs8 -topk8 -inform PEM -outform DER -in developer_key.pem -out developer_key -nocrypt"; \
	  exit 1; \
	fi

need-265:
	@if [ ! -f "$(HOME)/.Garmin/ConnectIQ/Devices/$(DEVICE_265)/compiler.json" ]; then \
	  echo "The $(DEVICE_265) device files are missing from ~/.Garmin/ConnectIQ/Devices (docs/setup.md)."; \
	  exit 1; \
	fi

need-podman:
	@command -v podman >/dev/null || { echo "The simulator runs in Podman. Install it with: sudo dnf install podman"; exit 1; }
