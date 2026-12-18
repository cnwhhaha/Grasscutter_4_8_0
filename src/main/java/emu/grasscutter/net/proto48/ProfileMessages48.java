package emu.grasscutter.net.proto48;

import com.google.protobuf.CodedOutputStream;
import emu.grasscutter.net.packet.BasePacket;
import java.io.*;
import java.util.Collection;

/** The 4.8 picture-list messages have no counterpart in the bundled legacy Java schema. */
public final class ProfileMessages48 {
    private ProfileMessages48() {}

    public static int opcode(String name) {
        return switch (name) {
            case "GetProfilePictureDataReq" -> 23900; // HKPKGEICGEC: empty request.
            case "GetProfilePictureDataRsp" -> 23999; // HNDCNCAPOIC: ids=12, retcode=7.
            default -> 0;
        };
    }

    public static final class PictureListPacket extends BasePacket {
        public PictureListPacket(Collection<Integer> ids) {
            super(opcode("GetProfilePictureDataRsp"));
            try {
                var bytes = new ByteArrayOutputStream();
                var output = CodedOutputStream.newInstance(bytes);
                for (int id : ids) output.writeUInt32(12, id);
                output.flush();
                setData(bytes.toByteArray());
            } catch (IOException exception) {
                throw new IllegalStateException("Unable to encode profile pictures", exception);
            }
        }
    }
}
