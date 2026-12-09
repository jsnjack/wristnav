# To do

What is left from the battery, performance and UX review of December 2026.
Its 10 bugs and 16 ranked improvements are done (v0.12.1). The review report
itself is not in git.

## Measure first

These five measurements decide whether the ideas below are worth doing. They
need the real FR255 and phone, so a test walk or ride. Log no positions.

- [ ] **Redraw rate** while walking and riding: count how often
  `NavController.updatePosition` returns true. This shows what the steady
  heading and the redraw trims actually save.
- [ ] **Work and time per frame** on the FR255, with anti-aliasing and street
  joints on and off: build with `monkeyc -k` and profile on the watch, since
  simulator timings mean nothing. This decides the anti-aliasing and joint
  ideas below.
- [ ] **Seconds per KB over the watch link** for 2.4, 4.8 and 9.6 KB chunks:
  log a timestamp at each `WatchLink` SUCCESS. This decides the chunk size and
  whether a compact street encoding is worth a protocol change.
- [ ] **Multi-band GPS** (the FR255 has no SatIQ, so it uses all systems on
  L1 and L5): its battery cost per hour, and whether it cuts false off-route
  alarms among tall buildings. Compare one-hour walks with and without "GPS
  only", logging `Position.Info.accuracy` and the battery level before and
  after.
- [ ] **Delays:** the time from sharing a place to guidance, and the reroute
  delay with the phone screen off: log a timestamp at each step. This shows
  whether reroutes need a short wakelock.

## Check on a test ride

- [ ] The map heading feels steady on the route and follows off it.
- [ ] The watch link starts again on its own after Garmin Connect restarts.
- [ ] Street names on BRouter routes are right outside central Amsterdam,
  especially at complex junctions.

## Next

- [ ] On a walk, check the pause menu: START, Resume, and Save closing the
  app and ending navigation on the phone.
- [ ] Try GPX import on a real downloaded track: a walk in nature and one in
  town, checking that bends without a junction stay quiet.

## Later, in rough order

- [ ] Fewer joint circles and no anti-aliasing on streets (S; compare on the
  device).
- [ ] Larger street chunks, then a compact street encoding (M–L).
- [ ] Packed street coordinates (M).
- [ ] Recovery after Android stops the phone app's process (M).
- [ ] Small cues, S each: pause guidance, confirm a correct turn, a buzz for
  the last stretch, and "To start: 120 m".

## Left out on purpose

- Opening the watch app as soon as the preview appears: it would put a prompt
  on the watch even for a preview you then cancel.
- A cached street bitmap, until the measurements above justify it.
- Changes to the routing profile (such as BRouter's 40 m turn merging), until
  an A/B test of 5–10 Amsterdam rides supports them.
- Left/right vibration codes: the evidence argues against them.
