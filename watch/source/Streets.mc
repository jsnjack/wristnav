import Toybox.Lang;

//! Street kinds shared with the phone app (docs/protocol.md).
module StreetKind {
    enum {
        MAIN = 0,
        MINOR = 1,
        PATH = 2
    }
}

//! The streets around a route, kept as the phone sent them, with a bounding
//! box per street so drawing can skip what is off screen.
//!
//! Each record is [kind byte][point count byte] followed by that many
//! big-endian int16 x, y pairs in metres.
class Streets {
    //! The phone's id for this street set.
    public var id as Number;
    public var bytes as ByteArray;
    //! Byte offset of each street's first point.
    public var starts as Array<Number>;
    public var counts as Array<Number>;
    public var kinds as Array<Number>;
    public var minX as Array<Number>;
    public var minY as Array<Number>;
    public var maxX as Array<Number>;
    public var maxY as Array<Number>;

    function initialize(id as Number, bytes as ByteArray) {
        self.id = id;
        self.bytes = bytes;
        starts = [] as Array<Number>;
        counts = [] as Array<Number>;
        kinds = [] as Array<Number>;
        minX = [] as Array<Number>;
        minY = [] as Array<Number>;
        maxX = [] as Array<Number>;
        maxY = [] as Array<Number>;
        var offset = 0;
        var size = bytes.size();
        while (offset + 2 <= size) {
            var kind = bytes[offset];
            var count = bytes[offset + 1];
            var start = offset + 2;
            var end = start + count * 4;
            if (end > size) {
                break;
            }
            var x0 = 32767;
            var y0 = 32767;
            var x1 = -32768;
            var y1 = -32768;
            for (var o = start; o < end; o += 4) {
                var x = Codec.int16(bytes, o);
                var y = Codec.int16(bytes, o + 2);
                if (x < x0) { x0 = x; }
                if (x > x1) { x1 = x; }
                if (y < y0) { y0 = y; }
                if (y > y1) { y1 = y; }
            }
            starts.add(start);
            counts.add(count);
            kinds.add(kind);
            minX.add(x0);
            minY.add(y0);
            maxX.add(x1);
            maxY.add(y1);
            offset = end;
        }
    }

    //! Joins the base64 chunks of a street set, in order.
    static function fromChunks(id as Number, chunks as Array<String>) as Streets {
        var bytes = []b;
        for (var i = 0; i < chunks.size(); i++) {
            bytes.addAll(Codec.fromBase64(chunks[i]));
        }
        return new Streets(id, bytes);
    }

    //! The number of streets in the set.
    function size() as Number {
        return starts.size();
    }
}
