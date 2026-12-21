# Streets

The watch draws the streets around the route from OpenStreetMap. The phone
takes them from OpenFreeMap's vector tiles, the same tiles the phone's map
draws, when a route is found (`streets/TileStreets.kt`), encodes them for the
watch (`streets/StreetEncoder.kt`) and sends them in chunks
(see [protocol.md](protocol.md)).

Up to version 0.2.0 the streets came from the public Overpass API. On
2026-12-06 it took 45 s to answer for a 1 km walk, and its second server
answered 504, so for longer walks the streets never arrived and the watch
showed no intersections. The tiles come from a CDN: a 1 km walk takes 4 tiles
and under 2 s, a 7 km walk 10 tiles and about 1 s.

## Tiles

`Tiles.TILE_JSON` (`https://tiles.openfreemap.org/planet`) lists the URL of
the current tiles, which names OpenFreeMap's weekly build, so the phone reads
it before each download. It then fetches every zoom-14 tile within the street
radius plus 50 m of the route (`Tiles.along`), four at a time and at most 64.
Zoom 14 is the highest zoom and the only one with footpaths; one tile is about
1.5 km wide in the Netherlands, and 100–1,000 KB (less on the wire, since the
server compresses it). An empty tile, such as open sea, is a valid tile of 85
bytes with HTTP 200.

Both come through a 100 MB disk cache (`HttpResponseCache`, installed in
`WristnavApplication`), which follows OpenFreeMap's headers: the TileJSON
keeps an hour, and a tile, whose URL names its build, ten years. So a walk
in an area the phone has seen since the last weekly build downloads no
tiles, and the streets after a reroute come sooner. Only requests that pass
`cache = true` (`Http.get`, `Http.getBytes`) may come from the cache:
router and search answers never do, so a route is always fresh.

`VectorTile` reads the tile's protobuf itself (Mapbox Vector Tile 2.1) and
keeps only the lines of the `transportation` layer, and the names of the
`transportation_name` layer for naming turns (docs/routing.md), in the
OpenMapTiles schema:

| `class` (`subclass`) | Kind |
|----------------------|------|
| trunk, primary, secondary, tertiary | MAIN |
| minor; service; path (pedestrian) | MINOR |
| path (footway, path, steps, cycleway, bridleway); track | PATH |
| motorway, busway, transit, rail, ferry, pier, path (platform, corridor) | left out |

Also left out: service roads with `service` = driveway, parking_aisle or
drive-through, lines with `access` = no (OpenMapTiles' value for private and
no-access ways), and indoor lines. The watch draws MAIN widest and on top.

Unlike the old Overpass query, the tiles cannot tell a pavement mapped as its
own line from any other footway, so where pavements are mapped separately
some streets draw with a parallel footpath beside them.

A tile line stops a little past the tile's edge, so a street that crosses
tiles arrives as pieces that overlap by a few metres; the watch draws them as
one line.

If the tile list or any tile fails, the whole download fails and the session
retries after 15 s, 30 s, 60 s … up to 5 minutes while the walk lasts
(`retryDelay`). The route goes to the watch before the streets, so a walk
without streets still has the route, the turns and the track.

The fixture `src/test/resources/tiles/openfreemap-dam-14-8414-5384.pbf` is the
real tile around Dam Square, cut down to its `transportation` and
`transportation_name` layers (OpenFreeMap build 20261122).

### What a free ride reads

A free ride has no streets on the watch, but the phone tells it what is
around from the same tiles (`VectorTile.facts`, `explore.Surroundings`;
[protocol.md](protocol.md#a-free-rides-surroundings)): the four zoom-14
tiles nearest the rider (`Tiles.around`), which hold everything within half
a tile, about 750 m in the Netherlands. It reads three layers:

| Layer | Kept | For |
|-------|------|-----|
| `transportation_name` | named lines of the kinds above | the street |
| `place` | neighbourhood, hamlet, quarter, suburb, village, town, city (`PlaceKind`) | the area |
| `poi` | drinking_water, toilets, bicycle (bike shops), cafe; named museum, attraction (with viewpoints), castle (with ruins), monument, place_of_worship (`PoiKind`) | Nearby, landmarks |

Every point of interest is in the zoom-14 tiles: the tile at Oud-West holds
3,153, among them 56 drinking water taps, so the phone keeps only these
classes. Quarters and neighbourhoods appear only from zoom 13 or 14. A place
is one point, where the map writes its name, so the nearest is a guess near
a border; protocol.md says how the area is chosen. Amenity
bicycle_repair_station and historic memorial are not in the tiles.

The fixture `openfreemap-dam-14-8414-5384-places.pbf` is the same tile from
build 20261214, cut down to its `place` layer and the `poi` features of the
classes above.

### History's sketches

Each journey in History's list shows its way over a sketch of the map
([navigation.md](navigation.md#history-history-uihistoryuikt)), read from
the same tiles (`VectorTile.sketch`, `TileStreets.sketch`, `history.Sketch`).
The square takes the highest zoom, up to 14, at which it spans at most one
and a half tiles (`Sketch.zoom`), so it reads at most nine tiles, usually
four: zoom 14 for a walk in town, 12 for a ride across Amsterdam. Finer
detail would fall within one pixel. A sketch fails as a whole when one of
its tiles does. It reads five layers:

| Layer | Kept | Drawn as |
|-------|------|----------|
| `water` | every area | water |
| `waterway` | every line | a thin water line |
| `park` | every area | park |
| `landcover` | grass, wood | park |
| `transportation` | motorway to secondary; tertiary; minor, service, raceway, busway; track, path; never a tunnel (`SketchKind.road`) | streets in three widths, then paths |

Railways, ferries and buildings are left out: at 56 dp they would only be
noise. In central Amsterdam a tile downloads in 80 to 170 KB compressed
(zoom 14 up to 530 KB, most of it buildings and points of interest), so a
sketch costs a few hundred KB once; the tiles of a route's streets are
often in the HTTP cache already, and a commute's tiles serve all its
journeys. Reading a tile takes a few milliseconds.

The fixtures `openfreemap-sketch-14-{8414,8415}-{5383,5384}.pbf` are the four
tiles under the walk from Dam to Centraal (build 20261122), cut down to
these layers and to the features near the walk's square.

## Encoding

`StreetEncoder.encode` turns ways into street records:

1. Densify each way to a point every 25 m, so a long straight street that
   crosses the corridor without a node inside it is still found.
2. Clip to the corridor: the street radius (Settings: 150 m walking, 100 m
   cycling, since a ride covers more ground for the same 32 KB and a rider
   needs the streets at the route most) plus 40 m around the route
   (simplified at 10 m for speed). Each
   piece keeps one point beyond each end, so streets run off the screen
   instead of stopping short.
3. Simplify with Douglas–Peucker, 2 m tolerance.
4. Split pieces over 255 points (one count byte per record).
5. If the set is over 32,000 bytes, counting 4 bytes a point as the watch
   keeps them, simplify again at 4 m, then 8 m. If it is
   still too big, it is trimmed (`StreetSet.trimmed`): each street splits
   into the part within half the radius and the rest, and the parts fill the
   set in order of distance from the route, a minor street counting 20 m
   farther than a main one and a path 40 m (20 m by bike, since cycleways
   are paths). Any part within 50 m of a turn counts as on the route, so
   every junction keeps its streets. Cross streets thus get shorter before
   whole streets go. A record that does not fit is skipped and smaller ones
   still fill the rest. In a test city of nine copies of the Dam tile, a
   13 km ride at 250 m used to keep no paths at all and fewer streets at its
   turns than at 100 m; now it keeps about 11 KB of paths and the same
   junctions (`StreetsTest.aDenseCityKeepsPathsAndJunctionsAtAnyRadius`).
6. Order the records by where along the route each comes closest to it, and
   cut the set into chunks of whole records (`StreetEncoder.chunks`), each
   point a step of 2 bytes from the one before ([protocol.md](protocol.md)).

The link takes about 12 seconds a chunk (a 10.5 km ride's 11 chunks took
2 min 36 s on 2026-12-09). Two things shorten the wait:

- On the link a full set takes about 19,000 bytes instead of 32,000, so
  8 chunks instead of 14, because points are steps from the one before.
- The watch draws each chunk as it arrives: the streets around the start
  show with the first chunk, and the rest fill in along the route.

The watch keeps the set in `Application.Storage`. Indexed, a 32 KB set takes
about 200 KB of the FR255's memory (see below), which leaves room for the
route, the track and the drawing.

## On the watch

The watchdog closes a watch app ("Code Executed Too Long") when one call (a
phone message, a timer, a screen update) runs more than 120,000 bytecodes, the
FR255's `watchdogCount`. On 2026-12-07 a 32 KB street set for a bike ride
crashed the watch twice: the watch read the whole set when its last chunk
arrived, so it never kept the set, and the ride showed no streets. The
simulator enforces the limit when it runs the app (the demo build, `make
screenshots`) but not in unit tests, so try heavy sets in the demo build.

To stay under the limit, `Streets.index` reads the chunks in steps of 500
points, counting each street as 3 more (`NavController.INDEX_POINTS`): the
first step when a chunk arrives, then one every 50 ms until the chunks that
have arrived are read. A chunk of about 480 city blocks of two points takes
about five steps, and a full set of 8,000 points about 30. The screen redraws
each time the chunks in are read. One call can read about 1,600 points in the
simulator; on 2026-12-10 the demo build read a set of 8,000 points in steps
within a second. A step decodes each street's points once into `xs` and `ys`, keeps
its bounding box, and files it by kind under the 256 m cell of the box's
south-west corner; a street wider or taller than a cell goes in a list that
every lookup checks. At start-up only the timer indexes the stored set, as one
piece, since start-up has just decoded the route and a set stored before 0.17
has records cut across its chunks.

An indexed full set takes about 200 KB of the app's 512 KB, so two do not fit:
the watch drops the old set at the first chunk of the new one, sets aside
room for the new set's `n` points, and shows the new streets as they come.
The stored set changes only when the new one is complete.

Each frame asks for the streets whose box meets the grid box around the
visible map (`Streets.overlapping`): the round screen above the turn panel,
widened by half the widest pen (`MapView.setVisibleBox`).
That box is about 80 % of the square around the whole screen on average over
headings, and two thirds when the map faces a compass point, so fewer streets are
looked up and more of the budget goes to those that show. The lookup checks
only the cells that box covers. In the simulator a frame can draw about 1,800 street points, or
1,500 beside a long route and a full track, so the lookup stops at 1,000
(`MapView.STREET_BUDGET`): one for each street it checks, plus the points of
each street it returns. Over the budget it leaves out the paths, then the
minor streets, as the phone's encoder does. Sets of a city centre and of two
and four times its density ran in the simulator at the widest zooms with an
800-point route and a full track.

## Coverage after a reroute

The street set covers a corridor around the route it was downloaded for. When
a reroute produces a route with any point farther than radius − 40 m from the
old route, the phone downloads a new set for the new route and sends it with a
new `sid` (`NavigationSession.covers`). Until it arrives the watch keeps
drawing the old set.

The route draws twice, first wider in the background's colour as an edge,
then in its own (`MapView.drawRoute`). A frame finds the visible segments
once, leaves out points less than 4 px from the one before, and stops after
200 segments (`ROUTE_BUDGET`); the walker sees the rest on getting nearer.
Above 100 drawn segments the edge is left out (`OUTLINE_BUDGET`). On
2026-12-17 a demo build with 1,320 street points, a full track and the whole
route on the screen at the widest zoom had about 25,000 bytecodes to spare
with 200, 400 and 800 route points. Version 0.25 crashed there from about 500.
