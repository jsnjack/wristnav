# Streets

The watch draws the streets around the route from OpenStreetMap. The phone
downloads them from the Overpass API when a route is found, encodes them for
the watch (`streets/StreetEncoder.kt`) and sends them in chunks
(see [protocol.md](protocol.md)).

## Servers

`Overpass.SERVERS` lists the public servers in the order they are tried:

1. `https://overpass-api.de/api/interpreter`
2. `https://maps.mail.ru/osm/tools/overpass/api/interpreter`

On 2026-12-06 `overpass.private.coffee` and `overpass.kumi.systems` failed and
are left out. Public Overpass servers are busy and sometimes refuse queries
for minutes, which is why the street download retries while the walk lasts
(15 s, 30 s, 60 s … up to 5 minutes between attempts) and why the route is
sent to the watch before the streets. A walk without streets still has the
route, the turns and the track.

A busy server can answer HTTP 200 with an HTML error page, or with JSON that
holds a `remark` (for example a timeout) and no elements. `Overpass.parse`
treats both as failures, so the next server is tried.

## The query

`Overpass.query` asks for every way within the street radius (150 m by
default; 100, 150 or 250 m in Settings) of the route line, sampled down to at
most 120 points:

- **kept:** `highway` = trunk, primary, secondary, tertiary (and their links),
  unclassified, residential, living_street, pedestrian, service, road,
  footway, path, steps, cycleway, track, bridleway;
- **left out:** pavements and crossings mapped as separate lines
  (`footway`, `path` or `cycleway` = `sidewalk` or `crossing`), driveways,
  parking aisles and drive-throughs, areas (`area=yes`), and private or
  no-access ways. These would draw each street two or three times.

Ways become three kinds: MAIN (trunk to tertiary), MINOR (unclassified to
road) and PATH (footway to bridleway). The watch draws MAIN widest and on top.

## Encoding

`StreetEncoder.encode` turns ways into street records:

1. Densify each way to a point every 25 m, so a long straight street that
   crosses the corridor without a node inside it is still found.
2. Clip to the corridor: the street radius plus 40 m around the route
   (simplified at 10 m for speed). Each
   piece keeps one point beyond each end, so streets run off the screen
   instead of stopping short.
3. Simplify with Douglas–Peucker, 2 m tolerance.
4. Split pieces over 255 points (one count byte per record).
5. If the set is over 32,000 bytes, simplify again at 4 m, then 8 m. If it is
   still too big, leave out the paths, then add main streets before minor
   ones until the set is full.

The watch keeps the set in `Application.Storage`; 32 KB leaves room in the
FR255's memory for the route, the track and the drawing.

## Coverage after a reroute

The street set covers a corridor around the route it was downloaded for. When
a reroute produces a route with any point farther than radius − 40 m from the
old route, the phone downloads a new set for the new route and sends it with a
new `sid` (`NavigationSession.covers`). Until it arrives the watch keeps
drawing the old set.
