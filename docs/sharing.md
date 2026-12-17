# Sharing a place and searching

The usual way to start a walk is Share on a place in Google Maps, then pick
Wristnav. The app also opens `geo:` links, and its search bar suggests places
as you type. Shares and links are parsed in `share/SharedPlace.kt` and run by
`Navigator.find`; suggestions come from `search/Photon.kt` through
`Navigator.suggest`, and `search/PlaceFinder.kt` decides which service answers
when Photon fails.

## What arrives

`MainActivity` accepts three intents:

| Intent | Example | Parsed by |
|--------|---------|-----------|
| `SEND` with `text/plain` | `Café Restaurant Amsterdam\nhttps://maps.app.goo.gl/AbC123` | `SharedText.fromShare`, then `SharedText.parse` |
| `VIEW` with a `geo:` URI | `geo:52.37,4.90?q=52.37,4.90(Station)` | `Geo.parse` |
| typed in the search box | `Rijksmuseum` or `52.36, 4.885` | `SharedText.parse` |

Google Maps shares the place name on the first line (an address on the next
lines for some places) and a short `maps.app.goo.gl` link. The first line
becomes the place name, unless it is "Dropped pin", "Shared location",
"My location" or "Pinned location".

Read the share with `getCharSequenceExtra`, never `getStringExtra`: Google
Maps sends formatted text, which is a `CharSequence` but not a `String`, and
`getStringExtra` then returns null. Until version 0.2 that made every share
from Google Maps do nothing. Some apps put the place name only in
`EXTRA_SUBJECT`, so `SharedText.fromShare` puts the subject on the first line
when the text does not contain it already. wahoo-share, which has worked with
Google Maps shares for months, reads them the same way.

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
links itself, at most 8 hops, and checks every URL on the way for a position.
It sends a desktop browser's User-Agent (`LinkResolver.BROWSER_USER_AGENT`):
Google answers an app's or a phone browser's User-Agent with `intent://` and
Play Store redirects instead of the plain 302s that carry the place.
In the EU, Google may redirect to `consent.google.com`; the resolver skips the
consent page by taking its `continue=` URL. When the last page has no position
in its URL, the resolver tries the query text, then the `center=` of the
preview image that place pages embed, and finally the shared place name. If
all of that fails, the app says "That link could not be opened."

The formats of Google's links are not documented and change. When a share
stops working, look at the text that arrived (add it to `SharedPlaceTest`)
before changing the patterns.

## Searching by name

`PhotonSearch` asks Photon (`photon.komoot.io`), komoot's public search over
OpenStreetMap, which is made for search as you type: free, without a key, for
fair use. The search bar asks it 250 ms after typing pauses, from 2
characters, for up to 8 places, and shows each with its street, town and
distance. Links and coordinates typed into the bar get no suggestions; Enter
opens them.

The request carries the walker's last known position rounded to two decimals
(about 1 km), so the exact position stays on the phone, with
`zoom=14&location_bias_scale=0.1`. Without that stronger bias Photon ranks
famous places first: "haven" near Dam Square found canals in Monnickendam and
Hillegom before any street in Amsterdam, and "albert heijn" found a
distribution centre in Zaandam before the shops around the corner.

Even with the bias, a name that also exists elsewhere can rank a famous place
in another country first. So typed text is searched near the walker first and
wider only when nothing near matches (`PhotonSearch.searchNearFirst`):

1. within a box of ±0.25° of latitude around the rounded position (about 30 km
   each way, the walker's town and its neighbours);
2. then ±1.8° (about 200 km, the region or a small country);
3. then the whole world, still biased to the walker.

Photon can take seconds to answer (3 to 5 s a request in December 2026),
so the first two boxes are asked at the same time, and the region's answer
counts only when the town has no match: a place in another town then takes
one wait instead of two.

Suggestions do not wait for Photon (`Navigator.suggest`). The same text goes
at once to Android's geocoder (`PlaceSearch`, below), which answered in 0.1
to 0.2 s on a Galaxy A56: its places show first, Photon's replace them when
they come, and the geocoder's stay when Photon finds nothing. Before either,
the walker's own favourites and recent destinations that match show at once
(`SavedPlaces.matching`, below), and while a new answer is on its way the
suggestions for the text before that still match stay on the screen. The
log says how long each answer took and from whom (`search: 1 suggestions
from the phone's geocoder in 0.2 s`), never the text. Neither service
corrects a misspelling: "saloterdijk" finds nothing anywhere, "sloterdijk"
finds the station.

Inside a box Photon also returns loose matches (De Ruijterkade for "rue de
rivoli" in Amsterdam), so a nearby place counts only when every typed word
starts a word of its name or address, ignoring case and accents
(`PhotonSearch.matches`; the last word may be half typed). "kalverstraat"
therefore stays in Amsterdam, and "rue de rivoli" still reaches Paris.

Without a known position there is nothing to search near: the app asks for a
fix as soon as the screen opens (`Navigator.refreshHere`), and until it comes
the search is worldwide.

The public server answers HTTP 503 to a burst of about eight quick requests,
and a search can take three (two of them at once). Answers are therefore kept for the session (40
entries, by text and rounded position, in `PlaceFinder`).

A share whose text is a name or address picks the first match. A share names
its town, so it uses one worldwide search with the bias, not the near-first
steps. Google's place
name may be spelled differently in OpenStreetMap, so `PlaceFinder.searchShared`
tries the whole text, then the text without its first line (usually the
address alone), then the first line alone.

### Favourites and recent destinations

The walker can save places for quick navigation (`search/SavedPlaces.kt`,
kept by `SavedPlaceStore` as JSON in app-private preferences): one Home, one
Work and any number of places with a name of their own. The star on a
place's card saves it, choosing Home, Work or a name (the place's own to
begin with); on a saved place the star is filled and the same dialog offers
Remove. "Add home" and "Add work" on the start card open the search with
"Search for your home", and the place chosen there is saved and planned. A
place saved again within 30 m takes its new kind and name instead of being
saved twice, and a new Home or Work replaces the old one.

Every planned destination, except a tapped point named only by its
coordinates, goes first among the last 10 recent destinations. Tapping the
empty search bar lists the favourites, then the recents; typing lists those
whose label, name or address matches every typed word (the same rule as
`PhotonSearch.matches`), above the servers' answers, and leaves out a server's
place within 30 m of one already listed. Neither ever leaves the phone or
reaches a log.

### Saved routes

The same store keeps the routes the walker saved (`SavedRoute`): a start, or
none for wherever the phone is then, a destination, a mode and a name, which
is the destination's until the walker changes it. The way itself is not kept.
A route with the same mode and both ends within 30 m is the same route, so
saving it again replaces it. They are in the Google backup with the
favourites ([navigation.md](navigation.md#saved-routes)).

A search for a start ([navigation.md](navigation.md#a-start-of-your-own))
works as one for a destination, but looks near the destination first, whose
position goes to Photon and Nominatim rounded to two decimals too: the walk
may be in another town. A start chosen there is not a recent destination.

### When Photon fails

Photon answered in 3 to 5 s in December 2026, so a search request gives up
after 8 s without an answer (`Navigator.SEARCH_TIMEOUT_MS`); suggestions
come from the geocoder meanwhile, so the wait costs nothing on screen. Any failure (a
timeout, no connection, an HTTP error) makes the app leave Photon alone for
2 minutes (`PlaceFinder.REST_MS`), so the searches after it do not wait for
it again. In December 2026 Photon accepted connections but answered nothing
for hours, and the app waited 30 s on every search before falling back to a
geocoder that did not know the place. While Photon rests:

- **Suggestions** come from Android's `Geocoder` (`PlaceSearch`, Google's
  through Play services), which searches within about 30 km of the phone
  first. It knows addresses rather than the names of places, so when it finds
  nothing the app says "Suggestions are not working right now. Press Search
  to look it up." instead of "Nothing found".
- **The Search key and shares** ask Nominatim
  (`nominatim.openstreetmap.org`, `NominatimSearch`), OpenStreetMap's own
  search, free and without a key. Its usage policy allows at most one request
  a second and forbids search as you type, so it never makes suggestions, and
  its requests wait to stay a second apart. A request carries a viewbox of
  ±0.25° around the rounded position, which Nominatim prefers without
  excluding the rest, and the places found are listed nearest first. A share
  tries the same variants of its text as with Photon. Nominatim's answers
  are kept like Photon's.
- When Nominatim fails too, the geocoder answers. If that fails as well, the
  app says "Place search is not answering."
- A tap on the map is named by its coordinates at once.

The geocoder's answers are not kept, so the same text asks Photon again once
its rest is over.

## A point tapped on the map

A tap on the map makes that point the destination (`Navigator.pick`). Photon's
reverse search (`/reverse?lat=…&lon=…&limit=5`, `PhotonSearch.reverse`) names
it: the nearest answer within 100 m that is not a whole area (district, city,
county, state or country; Amsterdam's own node sits on Dam Square). The route
goes to the tapped point, not to the named place. Without an answer within
3 s, or with none close enough, the name is the coordinates; while Photon
rests after a failure, the coordinates name the point without asking it. The point is not
rounded: it is the destination, which the route servers get anyway.
