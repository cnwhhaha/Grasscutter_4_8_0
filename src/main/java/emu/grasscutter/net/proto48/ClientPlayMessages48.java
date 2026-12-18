package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.BasePacket;

/** Native 4.8 client-play messages, absent from the bundled legacy Java schema. */
public final class ClientPlayMessages48 {
    public static final int BIRD_BALL = 7;
    public static final int FAIRY_TALES_HAT = 8;
    private ClientPlayMessages48() {}

    public static int opcode(String name) {
        return switch (name) {
            case "ActivityStartClientPlayReq" -> 3703; // DEAGCPLMEPH
            case "ActivityStartClientPlayRsp" -> 596; // AHNPEOAFCIK
            case "ActivityEndClientPlayReq" -> 552; // OKOCHBOGLKB
            case "ActivityEndClientPlayRsp" -> 5984; // OMHKIJGOPFI
            default -> 0;
        };
    }

    public static int integer(UnknownFieldSet message, int tag) {
        var values = message.getField(tag).getVarintList();
        if (values.isEmpty()) return 0;
        long value = values.get(0);
        return value < 0 || value > Integer.MAX_VALUE ? -1 : (int) value;
    }

    public static UnknownFieldSet.Field integerField(int value) {
        return UnknownFieldSet.Field.newBuilder().addVarint(value).build();
    }

    public static UnknownFieldSet.Field messageField(ByteString value) {
        return UnknownFieldSet.Field.newBuilder().addLengthDelimited(value).build();
    }

    public static final class ClientPlayPacket extends BasePacket {
        private ClientPlayPacket(String name, UnknownFieldSet message) {
            super(opcode(name));
            setData(message.toByteArray());
        }
    }

    public static ClientPlayPacket startReply(int activity, int type, int level, int retcode) {
        return new ClientPlayPacket("ActivityStartClientPlayRsp", UnknownFieldSet.newBuilder()
                .addField(1, integerField(activity)).addField(6, integerField(level))
                .addField(7, integerField(retcode)).addField(13, integerField(type)).build());
    }

    public static ClientPlayPacket endReply(int activity, int type, int level, boolean cancel,
            int retcode, UnknownFieldSet result) {
        var message = UnknownFieldSet.newBuilder().addField(3, integerField(cancel ? 1 : 0))
                .addField(6, integerField(level)).addField(8, integerField(type))
                .addField(10, integerField(activity)).addField(11, integerField(retcode));
        if (result != null) message.addField(type == BIRD_BALL ? 1542 : 1186,
                messageField(result.toByteString()));
        return new ClientPlayPacket("ActivityEndClientPlayRsp", message.build());
    }
}
