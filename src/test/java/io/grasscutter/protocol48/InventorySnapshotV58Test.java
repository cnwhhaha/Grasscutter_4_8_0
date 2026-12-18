package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import io.netty.buffer.*;
import java.util.*;
import kcp.highway.Kcp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;

class InventorySnapshotV58Test {
    @BeforeAll static void initializeServerConfig(){emu.grasscutter.Grasscutter.getConfig();}
    private static final String SCHEMA = "inventory-snapshot-v58-4.8.pb";

    List<GameItem> items(int count) throws Exception {
        var json = new Gson();
        var material = json.fromJson("{\"id\":104003,\"itemType\":\"ITEM_MATERIAL\"}", ItemData.class);
        var weapon = json.fromJson("{\"id\":11501,\"itemType\":\"ITEM_WEAPON\",\"skillAffix\":[111501]}", ItemData.class);
        var relic = json.fromJson("{\"id\":75544,\"itemType\":\"ITEM_RELIQUARY\"}", ItemData.class);
        var furniture = json.fromJson("{\"id\":361001,\"itemType\":\"ITEM_FURNITURE\"}", ItemData.class);
        var result = new ArrayList<GameItem>();
        for (int i=0;i<count;i++) {
            var item = new GameItem(switch(i%4){case 0->material;case 1->weapon;case 2->relic;default->furniture;});
            item.setCount(i%4==0 || i%4==3 ? Integer.MAX_VALUE-i : 1);
            item.setLevel(20);
            item.setLocked(i%3==0);
            item.setExp(i%100);
            if (i%4==2) item.getAppendPropIdList().addAll(List.of(501021,501031,501041,501051));
            set(item,GameItem.class,"guid",(3333L<<32)+i+1);
            result.add(item);
        }
        return result;
    }

    @Test void largeLoginInventorySurvivesKcpAndRebuildsEverySavedItemWithoutGivingAnything() throws Exception {
        var inventory = items(50_000);
        var expected = new HashMap<Long,byte[]>();
        var old = emu.grasscutter.net.proto.PlayerStoreNotifyOuterClass.PlayerStoreNotify.newBuilder();
        for (var item:inventory) {
            var proto=item.toProto();expected.put(item.getGuid(),proto.toByteArray());old.addItemList(proto);
        }
        var oversized=Unpooled.wrappedBuffer(Protocol48.outbound("PlayerStoreNotify",old.build().toByteArray()));
        var kcp=new Kcp(123L,(data,ignored)->data.release());kcp.setMtu(1400);
        var restored=new HashMap<Long,byte[]>();
        try {
            assertTrue(oversized.readableBytes()>1_000_000);
            assertEquals(-2,kcp.send(oversized),"Original single snapshot exceeds 255 KCP fragments");
            var packets=PacketPlayerStoreNotify.inventoryPackets(inventory);
            assertTrue(packets.size()>10);
            int initial=0;
            for (var packet:packets) {
                var nativePacket=Protocol48.outbound(packet);
                var frame=Unpooled.wrappedBuffer(nativePacket.build());
                try {
                    assertTrue(frame.readableBytes()<=32*1024, "Bound the final translated frame");
                    assertEquals(0,kcp.send(frame));
                } finally {frame.release();}
                boolean first=packet instanceof PacketPlayerStoreNotify;
                if(first){initial++;assertEquals(1,initial);assertTrue(restored.isEmpty());}
                else assertInstanceOf(PacketStoreItemChangeNotify.class,packet);
                assertEquals(first?935:6355,nativePacket.getOpcode());
                var message=parse(SCHEMA,first?"AOKOEMCABCH":"FOGIHHJKLCM",nativePacket.getData());
                assertEquals(1,((Descriptors.EnumValueDescriptor)field(message,first?5:13)).getNumber());
                @SuppressWarnings("unchecked") var entries=(List<DynamicMessage>)field(message,first?14:8);
                for(var entry:entries){
                    long guid=(Long)field(entry,2);
                    assertNull(restored.put(guid,entry.toByteArray()),"No item is duplicated");
                }
            }
            assertEquals(1,initial);assertEquals(expected.keySet(),restored.keySet());
            expected.forEach((guid,bytes)->assertArrayEquals(bytes,restored.get(guid),"Preserve counts, levels, locks and equipment"));
            for(var item:inventory)assertArrayEquals(expected.get(item.getGuid()),item.toProto().toByteArray());
        } finally {oversized.release();kcp.release();}
    }

    @Test void emptyAndSmallInventoriesStillInitializeExactlyOnce() throws Exception {
        var empty=PacketPlayerStoreNotify.inventoryPackets(List.of());
        assertEquals(1,empty.size());assertInstanceOf(PacketPlayerStoreNotify.class,empty.get(0));
        var message=parse(SCHEMA,"AOKOEMCABCH",Protocol48.outbound(empty.get(0)).getData());
        assertTrue(((List<?>)field(message,14)).isEmpty());
        assertEquals(1,PacketPlayerStoreNotify.inventoryPackets(items(3)).size());
    }

    @Test void largeArtifactEntriesAreBatchedByBytesInsteadOfItemCount() throws Exception {
        var entries=items(200);
        for(var item:entries) if(item.getAppendPropIdList()!=null)
            for(int j=0;j<200;j++)item.getAppendPropIdList().add(501021);
        var packets=PacketPlayerStoreNotify.inventoryPackets(entries);
        assertTrue(packets.size()>1);
        for(BasePacket packet:packets) assertTrue(Protocol48.outbound(packet).build().length<=32*1024);
    }
}
