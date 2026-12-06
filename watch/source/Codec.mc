import Toybox.Lang;
import Toybox.StringUtil;

//! Decodes the binary payloads the phone app sends (docs/protocol.md).
module Codec {
    //! Decodes a base64 string into bytes.
    function fromBase64(text as String) as ByteArray {
        return StringUtil.convertEncodedString(text, {
            :fromRepresentation => StringUtil.REPRESENTATION_STRING_BASE64,
            :toRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY
        }) as ByteArray;
    }

    //! Reads a big-endian signed 16-bit number starting at offset.
    function int16(bytes as ByteArray, offset as Number) as Number {
        var value = (bytes[offset] << 8) | bytes[offset + 1];
        return value >= 32768 ? value - 65536 : value;
    }
}
