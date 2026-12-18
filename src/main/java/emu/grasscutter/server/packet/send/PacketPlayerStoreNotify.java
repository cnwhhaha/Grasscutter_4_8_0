package emu.grasscutter.server.packet.send;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ItemOuterClass.Item;
import emu.grasscutter.net.proto.PlayerStoreNotifyOuterClass.PlayerStoreNotify;
import emu.grasscutter.net.proto.StoreTypeOuterClass.StoreType;
import com.google.protobuf.CodedOutputStream;
import java.util.*;

public class PacketPlayerStoreNotify extends BasePacket {
    // KCP rejects messages requiring more than 255 fragments. Leave ample room for
    // the packet header and stay below the client's receive window as well.
    private static final int BATCH_BYTES = 32 * 1024;

    public PacketPlayerStoreNotify(Player player) {
        this(player.getInventory());
    }

    private PacketPlayerStoreNotify(Iterable<GameItem> items) {
        super(PacketOpcodes.PlayerStoreNotify);

        this.buildHeader(2);

        PlayerStoreNotify.Builder p =
                PlayerStoreNotify.newBuilder()
                        .setStoreType(StoreType.STORE_TYPE_PACK)
                        .setWeightLimit(GAME_OPTIONS.inventoryLimits.all);

        for (GameItem item : items) {
            Item itemProto = item.toProto();
            p.addItemList(itemProto);
        }

        this.setData(p.build());
    }

    /** Initialize the pack once; append the remaining saved items before AvatarDataNotify. */
    public static List<BasePacket> inventoryPackets(Iterable<GameItem> inventory) {
        var packets = new ArrayList<BasePacket>();
        var batch = new ArrayList<GameItem>();
        int bytes = 64;
        for (var item : inventory) {
            int size = item.toProto().getSerializedSize();
            int entryBytes = 2 + CodedOutputStream.computeUInt32SizeNoTag(size) + size;
            if (!batch.isEmpty() && bytes + entryBytes > BATCH_BYTES) {
                packets.add(batchPacket(packets.isEmpty(), batch));
                batch.clear();
                bytes = 64;
            }
            batch.add(item);
            bytes += entryBytes;
        }
        if (!batch.isEmpty() || packets.isEmpty())
            packets.add(batchPacket(packets.isEmpty(), batch));
        return packets;
    }

    private static BasePacket batchPacket(boolean first, List<GameItem> items) {
        return first ? new PacketPlayerStoreNotify(items) : new PacketStoreItemChangeNotify(items);
    }
}
