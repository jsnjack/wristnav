import Toybox.Lang;
import Toybox.Math;
import Toybox.StringUtil;

//! Decodes the binary payloads the phone app sends, and encodes the way
//! walked for it (docs/protocol.md).
module Codec {
    //! Decodes a base64 string into bytes.
    function fromBase64(text as String) as ByteArray {
        return StringUtil.convertEncodedString(text, {
            :fromRepresentation => StringUtil.REPRESENTATION_STRING_BASE64,
            :toRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY
        }) as ByteArray;
    }

    //! Encodes bytes as a base64 string.
    function toBase64(bytes as ByteArray) as String {
        return StringUtil.convertEncodedString(bytes, {
            :fromRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY,
            :toRepresentation => StringUtil.REPRESENTATION_STRING_BASE64
        }) as String;
    }

    //! Reads a big-endian signed 16-bit number starting at offset.
    function int16(bytes as ByteArray, offset as Number) as Number {
        var value = (bytes[offset] << 8) | bytes[offset + 1];
        return value >= 32768 ? value - 65536 : value;
    }

    //! Base64 of the points as big-endian int16 pairs x, y, whole metres
    //! on the walk's grid, as the phone sends route points.
    function points(xs as Array<Float>, ys as Array<Float>) as String {
        if (xs.size() == 0) {
            return "";
        }
        var bytes = new [xs.size() * 4]b;
        for (var i = 0; i < xs.size(); i++) {
            putInt16(bytes, i * 4, xs[i]);
            putInt16(bytes, i * 4 + 2, ys[i]);
        }
        return toBase64(bytes);
    }

    //! Base64 of the times as big-endian uint16 seconds since from, kept
    //! within 0 and 65535 (18 hours): "trkt" for the track's points.
    function seconds(ts as Array<Number>, from as Number) as String {
        if (ts.size() == 0) {
            return "";
        }
        var bytes = new [ts.size() * 2]b;
        for (var i = 0; i < ts.size(); i++) {
            var v = ts[i] - from;
            if (v < 0) {
                v = 0;
            } else if (v > 65535) {
                v = 65535;
            }
            bytes[i * 2] = (v >> 8) & 0xFF;
            bytes[i * 2 + 1] = v & 0xFF;
        }
        return toBase64(bytes);
    }

    //! Writes a rounded value, kept within the int16 range, at offset.
    function putInt16(bytes as ByteArray, offset as Number, value as Float) as Void {
        var v = Math.round(value).toNumber();
        if (v > 32767) {
            v = 32767;
        } else if (v < -32768) {
            v = -32768;
        }
        if (v < 0) {
            v += 65536;
        }
        bytes[offset] = (v >> 8) & 0xFF;
        bytes[offset + 1] = v & 0xFF;
    }
}
