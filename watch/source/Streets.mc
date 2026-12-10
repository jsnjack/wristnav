import Toybox.Lang;

//! Street kinds shared with the phone app (docs/protocol.md).
module StreetKind {
    enum {
        MAIN = 0,
        MINOR = 1,
        PATH = 2
    }
}

//! The streets around a route, with a bounding box per street and a lookup
//! by area, so drawing reads only the streets near the screen.
//!
//! The phone sends the streets in chunks of whole records, nearest the start
//! of the route first (docs/protocol.md). A record's header byte is COMPACT,
//! the kind times 32 and the point count up to SHORT_COUNT; with count bits
//! 0 a count byte follows. Each point, in metres, is a step from the one
//! before: signed bytes dx, dy, or ESCAPE and big-endian int16 x, y. The point
//! before a chunk's first is the origin. A phone before 0.17 sent records of
//! a kind byte, a count byte and int16 x, y for every point, cut across
//! chunks, which a set stored then still has. A full set holds about
//! 2,500 short streets or 8,000 points, more than one call can read before
//! the watchdog stops the app ("Code Executed Too Long"), so each chunk is
//! indexed in steps (index), and drawing shows the streets indexed so far.
//! Indexing decodes the points once, since drawing reads them on every frame
//! (docs/streets.md).
class Streets {
    //! Streets are filed by squares of 256 m (a shift of 8 bits).
    const CELL_SHIFT = 8;
    const CELL_METRES = 256;
    //! Added to an int16 coordinate to make it a positive cell number, 0-255.
    const CELL_OFFSET = 32768;
    //! Set in a record's header byte: points come as steps (since 0.17).
    const COMPACT = 0x80;
    //! The count bits of a header byte.
    const SHORT_COUNT = 0x1F;
    //! In place of dx: the point is int16 x, y in full.
    const ESCAPE = 0x80;

    //! The phone's id for this street set.
    public var id as Number;
    //! Every street's points in metres: street i has points firsts[i] to
    //! firsts[i + 1] - 1. Memory is short (a full set takes 200 KB of the
    //! app's 512 KB), so a street keeps only these and its box.
    public var xs as Array<Number>;
    public var ys as Array<Number>;
    public var firsts as Array<Number> = [0] as Array<Number>;
    public var minX as Array<Number> = [] as Array<Number>;
    public var minY as Array<Number> = [] as Array<Number>;
    public var maxX as Array<Number> = [] as Array<Number>;
    public var maxY as Array<Number> = [] as Array<Number>;
    // By kind: the streets no wider or taller than a cell, by the cell of
    // their box's south-west corner (cell x * 256 + cell y)...
    private var _cells as Array<Dictionary<Number, Array<Number>>>;
    // ...and the larger ones, which every lookup checks.
    private var _large as Array<Array<Number>>;
    //! Every chunk of the set has arrived, though some may wait to be indexed.
    public var complete as Boolean = false;
    // The phone's chunks until they are indexed, oldest first.
    private var _queue as Array<ByteArray> = [] as Array<ByteArray>;
    // Byte offset of the first record not indexed yet in the oldest chunk,
    // the point before it, and points decoded so far.
    private var _next as Number = 0;
    private var _x as Number = 0;
    private var _y as Number = 0;
    private var _points as Number = 0;

    //! An empty set with room for [points] points; add gives it its chunks.
    function initialize(id as Number, points as Number) {
        self.id = id;
        xs = new Array<Number>[points];
        ys = new Array<Number>[points];
        _cells = [{}, {}, {}] as Array<Dictionary<Number, Array<Number>>>;
        _large = [[], [], []] as Array<Array<Number>>;
    }

    //! A complete set from one chunk, with room for [points] points; 0 for
    //! room enough for records in the format before 0.17, 4 bytes a point.
    static function fromBytes(id as Number, bytes as ByteArray, points as Number) as Streets {
        var set = new Streets(id, points > 0 ? points : bytes.size() / 4);
        set.add(bytes);
        set.complete = true;
        return set;
    }

    //! Queues a chunk of whole records to be indexed.
    function add(bytes as ByteArray) as Void {
        _queue.add(bytes);
    }

    //! True while chunks wait to be indexed.
    function hasQueued() as Boolean {
        return _queue.size() > 0;
    }

    //! Indexes the next streets, stopping once about `points` points are read;
    //! a street counts 3 more, since filing it costs about as much. Returns
    //! isIndexed().
    function index(points as Number) as Boolean {
        var budget = points;
        while (budget > 0 && _queue.size() > 0) {
            budget = indexChunk(_queue[0], budget);
        }
        return isIndexed();
    }

    // Indexes records of the oldest chunk until the budget is spent or the
    // chunk is done, which leaves the queue; returns the budget left.
    private function indexChunk(data as ByteArray, budget as Number) as Number {
        var size = data.size();
        var offset = _next;
        var j = _points;
        var x = _x;
        var y = _y;
        var pointsX = xs;
        var pointsY = ys;
        var room = pointsX.size();
        while (offset < size && budget > 0) {
            var head = data[offset];
            var compact = head >= COMPACT;
            var kind = compact ? (head >> 5) & 3 : head;
            var count = compact ? head & SHORT_COUNT : 0;
            var o = offset + 1;
            if (!compact || count == 0) {
                if (o >= size) {
                    offset = size;
                    break;
                }
                count = data[o];
                o += 1;
            }
            if (kind > StreetKind.PATH) {
                kind = StreetKind.PATH;
            }
            if (j + count > room) {
                // Anything beyond the room the phone announced is left out.
                offset = size;
                break;
            }
            var first = j;
            var cut = false;
            var x0 = 32767;
            var y0 = 32767;
            var x1 = -32768;
            var y1 = -32768;
            // Codec.int16 inlined: this loop is most of the work.
            for (var k = 0; k < count; k++) {
                if (compact && o + 2 <= size && data[o] != ESCAPE) {
                    var dx = data[o];
                    var dy = data[o + 1];
                    x += dx >= 128 ? dx - 256 : dx;
                    y += dy >= 128 ? dy - 256 : dy;
                    o += 2;
                } else {
                    if (compact) {
                        o += 1;
                    }
                    if (o + 4 > size) {
                        cut = true;
                        break;
                    }
                    x = (data[o] << 8) | data[o + 1];
                    if (x >= 32768) { x -= 65536; }
                    y = (data[o + 2] << 8) | data[o + 3];
                    if (y >= 32768) { y -= 65536; }
                    o += 4;
                }
                pointsX[j] = x;
                pointsY[j] = y;
                j += 1;
                if (x < x0) { x0 = x; }
                if (x > x1) { x1 = x; }
                if (y < y0) { y0 = y; }
                if (y > y1) { y1 = y; }
            }
            if (cut) {
                // A cut-off last record is left out.
                j = first;
                offset = size;
                break;
            }
            var street = firsts.size() - 1;
            firsts.add(j);
            minX.add(x0);
            minY.add(y0);
            maxX.add(x1);
            maxY.add(y1);
            if (count < 2) {
                // Nothing to draw.
            } else if (x1 - x0 <= CELL_METRES && y1 - y0 <= CELL_METRES) {
                var cells = _cells[kind];
                var key = cell(x0) * 256 + cell(y0);
                var list = cells.get(key);
                if (list == null) {
                    cells.put(key, [street] as Array<Number>);
                } else {
                    list.add(street);
                }
            } else {
                _large[kind].add(street);
            }
            budget -= count + 3;
            offset = o;
        }
        _points = j;
        if (offset >= size) {
            // The next chunk starts from the origin.
            _queue = _queue.slice(1, null);
            _next = 0;
            _x = 0;
            _y = 0;
        } else {
            _next = offset;
            _x = x;
            _y = y;
        }
        return budget;
    }

    //! True once every chunk has arrived and every street is indexed.
    function isIndexed() as Boolean {
        return complete && _queue.size() == 0;
    }

    //! The streets whose boxes overlap the box from (left, bottom) to (right,
    //! top), in grid metres, in drawing order: [paths, minor streets, main
    //! streets]. Each street the lookup checks costs one, and each it finds
    //! costs its points too. The lookup goes through main streets, minor
    //! streets and paths in turn, and once the cost passes `budget` it leaves
    //! out that kind and the ones after it, as the phone does with a set that
    //! is too big.
    function overlapping(left as Float, bottom as Float, right as Float, top as Float,
            budget as Number) as Array<Array<Number>> {
        var l = left.toNumber();
        var b = bottom.toNumber();
        var r = right.toNumber();
        var t = top.toNumber();
        // A street filed in a cell reaches at most one cell east and north of it.
        var cx0 = cell(l - CELL_METRES);
        var cx1 = cell(r);
        var cy0 = cell(b - CELL_METRES);
        var cy1 = cell(t);
        var found = [[], [], []] as Array<Array<Number>>;
        var spent = 0;
        for (var kind = 0; kind < 3; kind++) {
            // Paths (kind 2) draw first, main streets (kind 0) last.
            var into = found[2 - kind];
            var cells = _cells[kind];
            for (var cx = cx0; cx <= cx1 && spent <= budget; cx++) {
                for (var cy = cy0; cy <= cy1 && spent <= budget; cy++) {
                    var list = cells.get(cx * 256 + cy);
                    if (list != null) {
                        spent = addOverlapping(list, l, b, r, t, into, spent);
                    }
                }
            }
            if (spent <= budget) {
                spent = addOverlapping(_large[kind], l, b, r, t, into, spent);
            }
            if (spent > budget) {
                found[2 - kind] = [] as Array<Number>;
                break;
            }
        }
        return found;
    }

    // Adds the streets of the list that overlap the box; returns the cost so far.
    private function addOverlapping(streets as Array<Number>, l as Number, b as Number, r as Number, t as Number,
            into as Array<Number>, spent as Number) as Number {
        var x0s = minX;
        var y0s = minY;
        var x1s = maxX;
        var y1s = maxY;
        var cost = spent + streets.size();
        for (var k = 0; k < streets.size(); k++) {
            var i = streets[k];
            if (x1s[i] >= l && x0s[i] <= r && y1s[i] >= b && y0s[i] <= t) {
                into.add(i);
                cost += firsts[i + 1] - firsts[i];
            }
        }
        return cost;
    }

    //! The cell, 0-255, of a coordinate in metres; beyond the int16 range, the nearest.
    private function cell(metres as Number) as Number {
        var c = (metres + CELL_OFFSET) >> CELL_SHIFT;
        return c < 0 ? 0 : (c > 255 ? 255 : c);
    }

    //! A stored set from its base64 chunks, which still need index before
    //! all of it is drawn. A set stored since 0.17 keeps its point count and
    //! its chunks read one by one, like the phone's. One stored before
    //! ([points] 0) has records cut across chunks, so they are read as one.
    static function fromChunks(id as Number, chunks as Array<String>, points as Number) as Streets {
        if (points <= 0) {
            var bytes = []b;
            for (var i = 0; i < chunks.size(); i++) {
                bytes.addAll(Codec.fromBase64(chunks[i]));
            }
            return fromBytes(id, bytes, 0);
        }
        var set = new Streets(id, points);
        for (var i = 0; i < chunks.size(); i++) {
            set.add(Codec.fromBase64(chunks[i]));
        }
        set.complete = true;
        return set;
    }

    //! The number of streets indexed so far; all of them once isIndexed().
    function size() as Number {
        return firsts.size() - 1;
    }
}
