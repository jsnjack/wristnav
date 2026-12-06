import Toybox.Lang;

//! The path walked so far, thinned so it never holds more than MAX_POINTS.
class Track {
    //! A new point is kept only this far from the previous one.
    const MIN_STEP_METRES = 8.0f;
    const MAX_POINTS = 400;

    public var xs as Array<Float> = [] as Array<Float>;
    public var ys as Array<Float> = [] as Array<Float>;

    function initialize() {
    }

    //! Adds a position when it is far enough from the last kept point.
    function add(x as Float, y as Float) as Void {
        var n = xs.size();
        if (n > 0 && Geo.distance(xs[n - 1], ys[n - 1], x, y) < MIN_STEP_METRES) {
            return;
        }
        xs.add(x);
        ys.add(y);
        if (xs.size() > MAX_POINTS) {
            thin();
        }
    }

    //! Forgets the whole track.
    function clear() as Void {
        xs = [] as Array<Float>;
        ys = [] as Array<Float>;
    }

    //! Drops every other point, keeping the newest.
    private function thin() as Void {
        var n = xs.size();
        var keptX = [] as Array<Float>;
        var keptY = [] as Array<Float>;
        for (var i = n - 1; i >= 0; i -= 2) {
            keptX.add(xs[i]);
            keptY.add(ys[i]);
        }
        keptX = keptX.reverse();
        keptY = keptY.reverse();
        xs = keptX;
        ys = keptY;
    }
}
