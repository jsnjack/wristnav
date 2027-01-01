import Toybox.Application;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;

//! Messages to and from the phone app (docs/protocol.md).
class PhoneLink {
    private var _onMessage as Method(message as Dictionary) as Void;

    function initialize(onMessage as Method(message as Dictionary) as Void) {
        _onMessage = onMessage;
        Communications.registerForPhoneAppMessages(method(:onPhoneMessage));
    }

    //! Receives one message from the phone app.
    function onPhoneMessage(message as Communications.PhoneAppMessage) as Void {
        var data = message.data;
        if (data instanceof Dictionary) {
            _onMessage.invoke(data);
        } else {
            Log.line("phone: ignored a message that is not a dictionary");
        }
    }

    //! Sends a message to the phone app; failures are logged.
    function send(message as Dictionary) as Void {
        sendThen(message, null);
    }

    //! Sends a message, then calls [done] with true once it reached the
    //! phone, or with false when it failed.
    function sendThen(message as Dictionary, done as Method(sent as Boolean) as Void or Null) as Void {
        if (Demo.SIMULATED_PHONE) {
            // The simulator stops at a modal dialog when nothing listens.
            Log.line("demo: would send '" + (message["t"] as String) + "'");
            if (done != null) {
                done.invoke(true);
            }
            // The phone's History takes every summary, and says so.
            var sum = message["sum"];
            if (sum instanceof Dictionary) {
                _onMessage.invoke({"t" => "got", "end" => sum["end"]});
            }
            return;
        }
        Communications.transmit(message as Dictionary<Communications.TransmitKeyType, Communications.TransmitType>, null,
            new TransmitLog(message["t"] as String, done));
    }

    //! True when the watch has a Bluetooth link to the phone.
    static function isConnected() as Boolean {
        return System.getDeviceSettings().phoneConnected;
    }
}

//! Logs messages that did not reach the phone, and calls back when asked.
class TransmitLog extends Communications.ConnectionListener {
    private var _type as String;
    private var _done as Method(sent as Boolean) as Void or Null;

    function initialize(type as String, done as Method(sent as Boolean) as Void or Null) {
        ConnectionListener.initialize();
        _type = type;
        _done = done;
    }

    function onComplete() as Void {
        finish(true);
    }

    function onError() as Void {
        Log.line("phone: sending '" + _type + "' failed");
        finish(false);
    }

    private function finish(sent as Boolean) as Void {
        var done = _done;
        if (done != null) {
            done.invoke(sent);
        }
    }
}
