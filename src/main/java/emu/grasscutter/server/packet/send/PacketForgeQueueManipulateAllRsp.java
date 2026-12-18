package emu.grasscutter.server.packet.send;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import java.util.List;

/** JODACPIDDCI: native all-queue result, with the established scoped forge-item translation. */
public class PacketForgeQueueManipulateAllRsp extends BasePacket {
    public PacketForgeQueueManipulateAllRsp(Retcode result,List<GameItem> items) {
        super(1);
        var output=UnknownFieldSet.Field.newBuilder();
        items.forEach(item -> output.addLengthDelimited(item.toItemParam().toByteString()));
        var proto=UnknownFieldSet.newBuilder().addField(7,UnknownFieldSet.Field.newBuilder()
                .addVarint(result.getNumber()).build()).addField(3,output.build()).build();
        setData(proto.toByteArray());
    }
}
