# Sharing a place

The usual way to start a walk is Share on a place in Google Maps, then pick
Wristnav. The app also opens `geo:` links and takes a typed name. All of it
is parsed in `share/SharedPlace.kt` and run by `Navigator.find`.

## What arrives

`MainActivity` accepts three intents:

| Intent | Example | Parsed by |
|--------|---------|-----------|
| `SEND` with `text/plain` | `Café Restaurant Amsterdam\nhttps://maps.app.goo.gl/AbC123` | `SharedText.parse` |
| `VIEW` with a `geo:` URI | `geo:52.37,4.90?q=52.37,4.90(Station)` | `Geo.parse` |
| typed in the search box | `Rijksmuseum` or `52.36, 4.885` | `SharedText.parse` |

Google Maps shares the place name on the first line (an address on the next
lines for some places) and a short `maps.app.goo.gl` link. The first line
becomes the place name, unless it is "Dropped pin", "Shared location" or
"My location".

`SharedText.parse` returns one of three things:

- **Coordinates** when the text or link holds a position: route straight away.
- **Link** for a short link: resolve it first (below).
- **Query** for a name or address: search with the geocoder.

## Positions in map URLs

`MapsUrl.coordinates` looks for a position in this order. The order matters:
a place URL also holds the map centre, which is near the place but not on it.

1. **Pin:** `!3d52.3600!4d4.8852` in the `data=` part of a place URL. This is
   the place itself. The last pin wins, since directions URLs list every stop.
2. **Parameter:** `q=`, `query=`, `ll=`, `daddr=`, `destination=` or `sll=`
   holding `lat,lon`.
3. **Directions:** for `/maps/dir/…/…`, the last stop, if it is a position.
4. **Path:** `/maps/place/52.36,4.885` or `/maps/search/52.36,4.885`.
5. **Centre:** `/@52.36,4.885,17z`, only in a `/maps/place/` URL.

Without a position, `MapsUrl.queryText` takes the text of `q`, `query`,
`daddr` or `destination`, the last stop of a directions URL, or the name in
`/maps/place/NAME`, and searches for it.

## Short links

`LinkResolver` follows the redirects of `maps.app.goo.gl`, `goo.gl` and `g.co`
links itself, at most 6 hops, and checks every URL on the way for a position.
In the EU, Google may redirect to `consent.google.com`; the resolver skips the
consent page by taking its `continue=` URL. When the last page has no position
in its URL, the resolver tries the query text, then the `center=` of the
preview image that place pages embed, and finally the shared place name. If
all of that fails, the app says "That link could not be opened."

The formats of Google's links are not documented and change. When a share
stops working, look at the text that arrived (add it to `SharedPlaceTest`)
before changing the patterns.

## Searching by name

`PlaceSearch` uses Android's `Geocoder` (Google's, through Play services; no
key needed) with the asynchronous API of Android 13 and later. It first
searches within about 0.3° (some 30 km) of the phone and only then
everywhere, and returns up to 6 places. A share picks the first result; a
typed search shows the list to choose from. On a phone without a geocoder
backend, search fails with "Place search is not available"; shared links with
a position still work.
