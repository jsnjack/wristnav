import Toybox.Lang;

//! The path walked so far, thinned so it never holds more than MAX_POINTS,
//! with the time each point was reached. A stop adds no point, so it shows
//! as a long time between two points (docs/protocol.md, "trkt").
class Track {
    //! A new point is kept only this far from the previous one.
    const MIN_STEP_METRES = 8.0f;
    const MAX_POINTS = 400;

    public var xs as Array<Float> = [] as Array<Float>;
    public var ys as Array<Float> = [] as Array<Float>;
    //! Seconds since 1970 for each point.
    public var ts as Array<Number> = [] as Array<Number>;

    function initialize() {
    }

    //! Adds a position reached at time t (seconds since 1970) when it is far
    //! enough from the last kept point.
    function add(x as Float, y as Float, t as Number) as Void {
        var n = xs.size();
        if (n > 0 && Geo.distance(xs[n - 1], ys[n - 1], x, y) < MIN_STEP_METRES) {
            return;
        }
        xs.add(x);
        ys.add(y);
        ts.add(t);
        if (xs.size() > MAX_POINTS) {
            thin();
        }
    }

    //! Forgets the whole track.
    function clear() as Void {
        xs = [] as Array<Float>;
        ys = [] as Array<Float>;
        ts = [] as Array<Number>;
    }

    //! Drops every other point, keeping the newest.
    private function thin() as Void {
        var n = xs.size();
        var keptX = [] as Array<Float>;
        var keptY = [] as Array<Float>;
        var keptT = [] as Array<Number>;
        for (var i = n - 1; i >= 0; i -= 2) {
            keptX.add(xs[i]);
            keptY.add(ys[i]);
            keptT.add(ts[i]);
        }
        xs = keptX.reverse();
        ys = keptY.reverse();
        ts = keptT.reverse();
    }
}
