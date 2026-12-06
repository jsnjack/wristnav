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
            System.println("phone: ignored a message that is not a dictionary");
        }
    }

    //! Sends a message to the phone app; failures are logged.
    function send(message as Dictionary) as Void {
        if (Demo.SIMULATED_PHONE) {
            // The simulator stops at a modal dialog when nothing listens.
            System.println("demo: would send " + message);
            return;
        }
        Communications.transmit(message as Dictionary<Application.PropertyKeyType, Application.PropertyValueType>, null,
            new TransmitLog(message["t"] as String));
    }

    //! True when the watch has a Bluetooth link to the phone.
    static function isConnected() as Boolean {
        return System.getDeviceSettings().phoneConnected;
    }
}

//! Logs messages that did not reach the phone.
class TransmitLog extends Communications.ConnectionListener {
    private var _type as String;

    function initialize(type as String) {
        ConnectionListener.initialize();
        _type = type;
    }

    function onComplete() as Void {
    }

    function onError() as Void {
        System.println("phone: sending '" + _type + "' failed");
    }
}
