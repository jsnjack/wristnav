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
//! The phone sends records of [kind byte][point count byte] followed by that
//! many big-endian int16 x, y pairs in metres. A full set of 32 KB holds about
//! 2,500 short streets or 8,000 points, more than one call can read before
//! the watchdog stops the app ("Code Executed Too Long"), so the set is
//! indexed in steps: call index until it returns true before drawing the set.
//! Indexing decodes the points once, since drawing reads them on every frame
//! (docs/streets.md).
class Streets {
    //! Streets are filed by squares of 256 m (a shift of 8 bits).
    const CELL_SHIFT = 8;
    const CELL_METRES = 256;
    //! Added to an int16 coordinate to make it a positive cell number, 0-255.
    const CELL_OFFSET = 32768;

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
    // The phone's bytes until they are indexed.
    private var _bytes as ByteArray;
    // Byte offset of the first record not indexed yet, and points decoded so far.
    private var _next as Number = 0;
    private var _points as Number = 0;
    private var _indexed as Boolean = false;

    function initialize(id as Number, bytes as ByteArray) {
        self.id = id;
        _bytes = bytes;
        // Every point takes 4 bytes, so this is room enough.
        xs = new Array<Number>[bytes.size() / 4];
        ys = new Array<Number>[bytes.size() / 4];
        _cells = [{}, {}, {}] as Array<Dictionary<Number, Array<Number>>>;
        _large = [[], [], []] as Array<Array<Number>>;
    }

    //! Indexes the next streets, stopping once about `points` points are read;
    //! a street counts 3 more, since filing it costs about as much. Returns
    //! isIndexed().
    function index(points as Number) as Boolean {
        var data = _bytes;
        var size = data.size();
        var offset = _next;
        var j = _points;
        var pointsX = xs;
        var pointsY = ys;
        var budget = points;
        while (offset + 2 <= size && budget > 0) {
            var kind = data[offset];
            if (kind > StreetKind.PATH) {
                kind = StreetKind.PATH;
            }
            var count = data[offset + 1];
            var start = offset + 2;
            var end = start + count * 4;
            if (end > size) {
                // A cut-off last record is left out.
                offset = size;
                break;
            }
            var x0 = 32767;
            var y0 = 32767;
            var x1 = -32768;
            var y1 = -32768;
            // Codec.int16 inlined: this loop is most of the work.
            for (var o = start; o < end; o += 4) {
                var x = (data[o] << 8) | data[o + 1];
                if (x >= 32768) { x -= 65536; }
                var y = (data[o + 2] << 8) | data[o + 3];
                if (y >= 32768) { y -= 65536; }
                pointsX[j] = x;
                pointsY[j] = y;
                j += 1;
                if (x < x0) { x0 = x; }
                if (x > x1) { x1 = x; }
                if (y < y0) { y0 = y; }
                if (y > y1) { y1 = y; }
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
            offset = end;
        }
        _next = offset;
        _points = j;
        if (offset + 2 > size) {
            _indexed = true;
            _bytes = []b;
        }
        return _indexed;
    }

    //! True once every street is indexed.
    function isIndexed() as Boolean {
        return _indexed;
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

    //! Joins the base64 chunks of a street set, in order. The set still needs
    //! index before it is drawn.
    static function fromChunks(id as Number, chunks as Array<String>) as Streets {
        var bytes = []b;
        for (var i = 0; i < chunks.size(); i++) {
            bytes.addAll(Codec.fromBase64(chunks[i]));
        }
        return new Streets(id, bytes);
    }

    //! The number of streets indexed so far; all of them once isIndexed().
    function size() as Number {
        return firsts.size() - 1;
    }
}
