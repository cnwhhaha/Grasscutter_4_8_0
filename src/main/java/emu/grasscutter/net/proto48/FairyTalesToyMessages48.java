package emu.grasscutter.net.proto48;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.BasePacket;

/** Exact 4.8 toy-exchange messages, absent from the legacy Java schema. */
public final class FairyTalesToyMessages48 {
    private FairyTalesToyMessages48() {}

    public static int opcode(String name) {
        return switch (name) {
            case "FairyTalesGetGiftStockReq" -> 4853; // PFFCOIOJJDO
            case "FairyTalesGetGiftStockRsp" -> 22892; // JPEKOLCIEKB
            case "FairyTalesSetWishListReq" -> 7900; // JGNEFJDPHHD
            case "FairyTalesSetWishListRsp" -> 24981; // NLBKFDHNNHG
            case "FairyTalesGetFriendWishListReq" -> 24443; // EAGEEJMIJCO
            case "FairyTalesGetFriendWishListRsp" -> 9078; // FFPHMEOHJLF
            case "FairyTalesGetRecvGiftListReq" -> 1973; // BBMPLKBAKEE
            case "FairyTalesGetRecvGiftListRsp" -> 9196; // EBNJGGANJEE
            default -> 0;
        };
    }

    public static final class ToyPacket extends BasePacket {
        public ToyPacket(String name, UnknownFieldSet fields) {
            super(opcode(name));
            setData(fields.toByteArray());
        }
    }
}
