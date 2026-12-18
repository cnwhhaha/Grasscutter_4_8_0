package emu.grasscutter.net.proto48;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.BasePacket;

/** Native Metropole Trials entry messages, verified against the 4.8 client. */
public final class FairyTalesCombatMessages48 {
    private FairyTalesCombatMessages48() {}

    public static int opcode(String name) {
        return switch (name) {
            case "FairyTalesEnterDungeonReq" -> 26922; // ALOBOJGLIFF
            case "FairyTalesEnterDungeonRsp" -> 22789; // FJABHIMPDHL
            default -> 0;
        };
    }

    public static final class CombatPacket extends BasePacket {
        private CombatPacket(int retcode) {
            super(opcode("FairyTalesEnterDungeonRsp"));
            setData(UnknownFieldSet.newBuilder().addField(10, UnknownFieldSet.Field.newBuilder()
                    .addVarint(retcode).build()).build().toByteArray());
        }
    }

    public static CombatPacket enterReply(int retcode) { return new CombatPacket(retcode); }
}
