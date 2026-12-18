package emu.grasscutter.net.proto48;

import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.proto.RegionInfoOuterClass.RegionInfo;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** The login wire layout from the verified 4.8 archive, independent of the old generated classes. */
public final class LoginMessages {
    private LoginMessages() {}

    public record TokenRequest(
            String accountUid, String accountToken, int keyId, String clientRandKey, int platformType) {}

    public static TokenRequest readTokenRequest(byte[] payload)
            throws InvalidProtocolBufferException {
        var fields = UnknownFieldSet.parseFrom(payload);
        return new TokenRequest(
                string(fields, 9), string(fields, 10), (int) number(fields, 43),
                string(fields, 450), (int) number(fields, 1));
    }

    public static String readLoginToken(byte[] payload) throws InvalidProtocolBufferException {
        return string(UnknownFieldSet.parseFrom(payload), 8);
    }

    public static byte[] tokenResponse(
            int uid, String accountUid, String token, int keyId, long seed,
            String serverRandKey, String sign, int retcode, String message) {
        return encode(out -> {
            text(out, 1, accountUid);
            text(out, 2, token);
            out.writeUInt32(4, 3);
            out.writeUInt32(10, uid);
            text(out, 12, message);
            if (keyId == 0 && retcode == 0) out.writeUInt64(13, seed);
            out.writeInt32(14, retcode);
            // The 4.8 client decrypts JKBNPAOCODO (1019) and verifies FPOMFDOPCGA (277).
            // Both are strings in the descriptor; their roles come from native client code.
            text(out, 277, sign);
            if (keyId != 0) out.writeUInt32(326, keyId);
            text(out, 1019, serverRandKey);
        });
    }

    public static byte[] loginResponse(RegionInfo info) {
        return encode(out -> {
            out.writeInt32(2, 0);
            if (info.getClientSilenceDataVersion() != 0) out.writeUInt32(8, info.getClientSilenceDataVersion());
            text(out, 9, info.getGameBiz().isEmpty() ? "hk4e_global" : info.getGameBiz());
            if (info.getClientDataVersion() != 0) out.writeUInt32(13, info.getClientDataVersion());
            if (info.hasResVersionConfig()) out.writeMessage(365, info.getResVersionConfig());
            text(out, 906, info.getClientSilenceVersionSuffix());
            text(out, 1033, info.getClientVersionSuffix());
        });
    }

    private static String string(UnknownFieldSet fields, int number) {
        var values = fields.getField(number).getLengthDelimitedList();
        return values.isEmpty() ? "" : values.get(values.size() - 1).toStringUtf8();
    }

    private static long number(UnknownFieldSet fields, int number) {
        var values = fields.getField(number).getVarintList();
        return values.isEmpty() ? 0 : values.get(values.size() - 1);
    }

    private static void text(CodedOutputStream out, int number, String value) throws IOException {
        if (value != null && !value.isEmpty()) out.writeString(number, value);
    }

    private interface Writer {
        void write(CodedOutputStream out) throws IOException;
    }

    private static byte[] encode(Writer writer) {
        var bytes = new ByteArrayOutputStream();
        var out = CodedOutputStream.newInstance(bytes);
        try {
            writer.write(out);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to encode a 4.8 login response", exception);
        }
    }
}
