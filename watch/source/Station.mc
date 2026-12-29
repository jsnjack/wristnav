import Toybox.Lang;

//! What to do next inside a station, as the phone numbers it
//! (docs/protocol.md, "ways").
module StationAction {
    enum {
        THROUGH = 0,
        STAIRS_UP = 1,
        STAIRS_DOWN = 2,
        STAIRS = 3,
        LIFT_UP = 4,
        LIFT_DOWN = 5,
        UP = 6,
        DOWN = 7,
        ENTRANCE = 8,
        EXIT = 9,
        PLATFORM = 10
    }
}

//! The part of the train to board, as the phone numbers it.
module TrainPart {
    enum {
        UNKNOWN = 0,
        FRONT = 1,
        MIDDLE = 2,
        REAR = 3
    }
}

//! The way through a station on one walk of a trip: before a ride, between
//! two, or after the last. GPS does not reach there, so the walker moves
//! through the steps with DOWN (docs/navigation.md, "Inside stations").
class StationWay {
    //! The planner's time for the whole walk, in seconds, streets included.
    public var seconds as Number;
    //! What to do, the floor, passage or platform it is about, and the metres to it.
    public var actions as Array<Number> = [] as Array<Number>;
    public var names as Array<String> = [] as Array<String>;
    public var metres as Array<Number> = [] as Array<Number>;
    //! The step the walker is at.
    public var at as Number = 0;

    function initialize(seconds as Number) {
        self.seconds = seconds;
    }

    function size() as Number {
        return actions.size();
    }

    //! The platform the way leads to; empty when unknown or on the way out.
    function platform() as String {
        var last = actions.size() - 1;
        return actions[last] == StationAction.PLATFORM ? names[last] : "";
    }

    //! Moves to another step; false past either end.
    function move(step as Number) as Boolean {
        var next = at + step;
        if (next < 0 || next >= actions.size()) {
            return false;
        }
        at = next;
        return true;
    }

    //! Only the platform is left: the train leaves from another one than the
    //! way was planned to, so its stairs no longer lead there.
    function onlyPlatform(name as String) as Void {
        actions = [StationAction.PLATFORM] as Array<Number>;
        names = [name] as Array<String>;
        metres = [0] as Array<Number>;
        at = 0;
    }

    //! Only what holds from any platform is left, the named passage and the
    //! end: the walker came with another train than planned, so the stairs
    //! may be other ones.
    function onlyPassage() as Void {
        var last = actions.size() - 1;
        var kept = [] as Array<Number>;
        var names = [] as Array<String>;
        for (var i = 0; i <= last; i++) {
            if (i == last || actions[i] == StationAction.THROUGH) {
                kept.add(actions[i]);
                names.add(self.names[i]);
            }
        }
        actions = kept;
        self.names = names;
        metres = [] as Array<Number>;
        for (var i = 0; i < kept.size(); i++) {
            metres.add(0);
        }
        at = 0;
    }

    //! 1 when the current step goes up a floor, -1 down, 0 otherwise.
    function climb() as Number {
        var action = actions[at];
        if (action == StationAction.STAIRS_UP || action == StationAction.LIFT_UP || action == StationAction.UP) {
            return 1;
        }
        if (action == StationAction.STAIRS_DOWN || action == StationAction.LIFT_DOWN || action == StationAction.DOWN) {
            return -1;
        }
        return 0;
    }

    //! One entry of a route message's "ways", or null when it is empty or malformed.
    static function fromEntry(entry as Object?) as StationWay? {
        if (!(entry instanceof Array) || entry.size() < 2) {
            return null;
        }
        var seconds = entry[0];
        var steps = entry[1];
        if (!(seconds instanceof Number) || !(steps instanceof Array) || steps.size() == 0) {
            return null;
        }
        var way = new StationWay(seconds);
        for (var i = 0; i < steps.size(); i++) {
            var step = steps[i];
            if (!(step instanceof Array) || step.size() < 3 || !(step[0] instanceof Number)
                    || !(step[1] instanceof String) || !(step[2] instanceof Number)) {
                return null;
            }
            way.actions.add(step[0] as Number);
            way.names.add(step[1] as String);
            way.metres.add(step[2] as Number);
        }
        return way;
    }
}

//! Where a walker gets off who missed their stop, and what goes back
//! (docs/protocol.md, "miss").
class WayBack {
    //! The stop after the walker's own.
    public var stop as String;
    public var lines as Array<String> = [] as Array<String>;
    public var headsigns as Array<String> = [] as Array<String>;
    public var platforms as Array<String> = [] as Array<String>;
    public var departs as Array<Number> = [] as Array<Number>;

    function initialize(stop as String) {
        self.stop = stop;
    }

    //! The first ride back at epoch or later; -1 when the phone knew none that late.
    function next(epoch as Number) as Number {
        for (var i = 0; i < departs.size(); i++) {
            if (departs[i] >= epoch) {
                return i;
            }
        }
        return -1;
    }

    static function fromMessage(message as Dictionary) as WayBack? {
        var stop = message["stop"];
        var list = message["list"];
        if (!(stop instanceof String) || !(list instanceof Array)) {
            return null;
        }
        var way = new WayBack(stop);
        for (var i = 0; i < list.size(); i++) {
            var e = list[i];
            if (e instanceof Array && e.size() >= 4 && e[0] instanceof String && e[1] instanceof String
                    && e[2] instanceof String && e[3] instanceof Number) {
                way.lines.add(e[0] as String);
                way.headsigns.add(e[1] as String);
                way.platforms.add(e[2] as String);
                way.departs.add(e[3] as Number);
            }
        }
        return way;
    }
}
