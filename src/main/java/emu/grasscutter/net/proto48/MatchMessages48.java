package emu.grasscutter.net.proto48;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.BasePacket;

/** Native matchmaking messages changed shape after the bundled Java protocol schema. */
public final class MatchMessages48 {
    private MatchMessages48() {}
    public static int opcode(String name) {
        return switch (name) {
            case "PlayerStartMatchReq" -> 20874; // MBHPOJILLHE
            case "PlayerStartMatchRsp" -> 20153; // NHNKNHALGDI
            case "PlayerMatchInfoNotify" -> 1931; // OPGJCFENJJB
            case "PlayerMatchSuccNotify" -> 2733; // IAGFOJHOHKN
            case "PlayerCancelMatchReq" -> 3176;
            case "PlayerCancelMatchRsp" -> 9759;
            case "PlayerConfirmMatchReq" -> 21862; // FICANPGFKNA
            case "PlayerConfirmMatchRsp" -> 24524; // JCMACEKDBEJ
            case "PlayerConfirmMatchResultReq" -> 22370; // DILFOKHEMAF
            case "PlayerConfirmMatchResultRsp" -> 25116; // DEEBPCICPLC
            case "PlayerMatchStopNotify" -> 22349; // FMOIHIBOCCK
            case "PlayerGeneralMatchConfirmNotify" -> 21714; // AFIEFDCOMNM
            case "PlayerGeneralMatchDismissNotify" -> 7521; // JGHPPOEICDM
            case "PlayerMatchAgreedResultNotify" -> 8538;
            default -> 0;
        };
    }
    public static final class MatchPacket extends BasePacket {
        public MatchPacket(String name, UnknownFieldSet fields) {
            super(opcode(name));
            if (getOpcode() == 0) throw new IllegalArgumentException(name);
            setData(fields.toByteArray());
        }
    }
}
