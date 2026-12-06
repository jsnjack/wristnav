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

`VectorTile` reads the tile's protobuf itself (Mapbox Vector Tile 2.1) and
keeps only the lines of the `transportation` layer, in the OpenMapTiles
schema:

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
real tile around Dam Square, cut down to its transportation layer.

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
