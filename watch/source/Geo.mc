import Toybox.Lang;
import Toybox.Math;

//! Geometry on the flat metre grid shared with the phone app (docs/protocol.md).
module Geo {
    //! Metres per degree of latitude on a sphere of radius 6,371,008.8 m.
    const METRES_PER_DEGREE = 111195.08d;

    //! Converts between degrees and metres east and north of a fixed origin.
    class Projection {
        public var lat0 as Double;
        public var lon0 as Double;
        private var _kx as Double;

        function initialize(lat0 as Double, lon0 as Double) {
            self.lat0 = lat0;
            self.lon0 = lon0;
            _kx = METRES_PER_DEGREE * Math.cos(Math.toRadians(lat0));
        }

        //! Returns [x, y]: metres east and north of the origin.
        function toLocal(lat as Double, lon as Double) as Array<Float> {
            return [((lon - lon0) * _kx).toFloat(), ((lat - lat0) * METRES_PER_DEGREE).toFloat()];
        }

        //! Returns [latitude, longitude] in degrees for a point on the grid.
        function toDegrees(x as Float, y as Float) as Array<Double> {
            return [lat0 + y.toDouble() / METRES_PER_DEGREE, lon0 + x.toDouble() / _kx];
        }

        //! True when this projection is centred on the given origin.
        function hasOrigin(lat as Double, lon as Double) as Boolean {
            return lat == lat0 && lon == lon0;
        }
    }

    //! Straight-line distance between two grid points, in metres.
    function distance(ax as Float, ay as Float, bx as Float, by as Float) as Float {
        var dx = bx - ax;
        var dy = by - ay;
        return Math.sqrt(dx * dx + dy * dy).toFloat();
    }

    //! True when the segment a–b lies wholly beyond one side of the box, so
    //! none of it can be on screen. Drawing skips such segments, which saves
    //! most of the drawing on a long route (docs/navigation.md, "Battery").
    function outside(ax as Float, ay as Float, bx as Float, by as Float,
            left as Float, bottom as Float, right as Float, top as Float) as Boolean {
        return (ax < left && bx < left) || (ax > right && bx > right)
            || (ay < bottom && by < bottom) || (ay > top && by > top);
    }

    //! Projects (px, py) onto the segment a–b. Returns [distance to the segment,
    //! position along it from 0 at a to 1 at b].
    function projectOnSegment(px as Float, py as Float, ax as Float, ay as Float, bx as Float, by as Float) as Array<Float> {
        var dx = bx - ax;
        var dy = by - ay;
        var len2 = dx * dx + dy * dy;
        var t = 0.0f;
        if (len2 > 0.0f) {
            t = ((px - ax) * dx + (py - ay) * dy) / len2;
            if (t < 0.0f) {
                t = 0.0f;
            } else if (t > 1.0f) {
                t = 1.0f;
            }
        }
        var qx = ax + t * dx - px;
        var qy = ay + t * dy - py;
        return [Math.sqrt(qx * qx + qy * qy).toFloat(), t];
    }
}
