package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;

import com.google.gson.Gson;
import emu.grasscutter.command.commands.GiveCommand;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.avatar.AvatarData;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.server.packet.send.PacketAvatarPropNotify;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;

class GiveAllV56Test {
    public static class TestAvatar extends Avatar {
        int saves, recalculations;
        @Override public void save(){saves++;}
        @Override public void recalcStats(boolean force){recalculations++;}
    }
    public static class TestInventory extends Inventory {
        List<GameItem> received;
        TestInventory(){super(null);}
        @Override public void addItems(Collection<GameItem> items){received.addAll(items);}
        @Override public void addCatalogItems(Collection<GameItem> items){received.addAll(items);}
    }
    public static class TestPlayer extends Player {
        AvatarStorage avatars; TestInventory inventory; List<BasePacket> packets;
        @Override public AvatarStorage getAvatars(){return avatars;}
        @Override public Inventory getInventory(){return inventory;}
        @Override public void sendPacket(BasePacket packet){packets.add(packet);}
    }
    Map<Integer,ItemData> items; Map<Integer,AvatarData> avatars;
    final Gson json=new Gson();
    @BeforeEach void setup(){
        items=new HashMap<>(GameData.getItemDataMap());avatars=new HashMap<>(GameData.getAvatarDataMap());
        GameData.getItemDataMap().clear();GameData.getAvatarDataMap().clear();
    }
    @AfterEach void restore(){
        GameData.getItemDataMap().clear();GameData.getItemDataMap().putAll(items);
        GameData.getAvatarDataMap().clear();GameData.getAvatarDataMap().putAll(avatars);
    }
    ItemData item(int id,String type){
        var d=json.fromJson("{\"id\":"+id+",\"itemType\":\""+type+"\",\"stackLimit\":9999}",ItemData.class);
        GameData.getItemDataMap().put(id,d);return d;
    }
    TestPlayer player() throws Exception {
        var p=allocate(TestPlayer.class);p.avatars=new AvatarStorage(p);p.packets=new ArrayList<>();
        p.inventory=allocate(TestInventory.class);p.inventory.received=new ArrayList<>();return p;
    }
    @Test void allIncludesLowIdsFurnitureArtifactsAndFormerlyBlacklistedWeapons() throws Exception {
        for(int i=0;i<205;i++)item(500+i,"ITEM_MATERIAL");
        item(910001,"ITEM_FURNITURE"); item(11101,"ITEM_WEAPON");item(999001,"ITEM_RELIQUARY");
        var p=player();new GiveCommand().execute(null,p,new ArrayList<>(List.of("all","x3","lv90")));
        var ids=new HashSet<Integer>();for(var d:p.inventory.received)ids.add(d.getItemId());
        assertEquals(GameData.getItemDataMap().keySet(),ids);
        assertEquals(3,p.inventory.received.stream().filter(i->i.getItemId()==704).findFirst().orElseThrow().getCount());
        assertEquals(3,p.inventory.received.stream().filter(i->i.getItemId()==999001).count());
        assertTrue(p.inventory.received.stream().filter(i->i.getItemId()==999001).allMatch(i->i.getLevel()==21));
        assertTrue(p.inventory.received.stream().filter(i->i.getItemId()==11101).allMatch(i->i.getLevel()==90));
    }
    @Test void bulkLevelUpdatesOwnedAvatarWithoutReplacingItsIdentityOrEquipment() throws Exception {
        var p=player();var d=json.fromJson("{\"id\":10000096,\"useType\":\"AVATAR_FORMAL\"}",AvatarData.class);
        GameData.getAvatarDataMap().put(d.getId(),d);
        var a=allocate(TestAvatar.class);set(a,Avatar.class,"avatarId",d.getId());set(a,Avatar.class,"guid",777L);
        a.setLevel(20);a.setExp(200);p.avatars.getAvatars().put(d.getId(),a);
        new GiveCommand().execute(null,p,new ArrayList<>(List.of("all","lv90")));
        assertSame(a,p.avatars.getAvatarById(d.getId()));assertEquals(777,a.getGuid());
        assertEquals(90,a.getLevel());assertEquals(0,a.getExp());assertEquals(6,a.getPromoteLevel());
        assertEquals(1,a.saves);assertEquals(1,a.recalculations);
        assertTrue(p.packets.stream().anyMatch(PacketAvatarPropNotify.class::isInstance));
    }
    @Test void implicitLevelDoesNotResetOwnedCharacters() throws Exception {
        var p=player();var d=json.fromJson("{\"id\":10000096,\"useType\":\"AVATAR_FORMAL\"}",AvatarData.class);
        GameData.getAvatarDataMap().put(d.getId(),d);var a=allocate(TestAvatar.class);
        set(a,Avatar.class,"avatarId",d.getId());a.setLevel(80);p.avatars.getAvatars().put(d.getId(),a);
        new GiveCommand().execute(null,p,new ArrayList<>(List.of("all")));assertEquals(80,a.getLevel());
    }
    @Test void fullLocalItemCatalogCanBeConstructedWithoutDroppingAnyStorableDefinition() throws Exception {
        for (String name : List.of("Material", "Weapon", "Reliquary", "HomeWorldFurniture"))
            for (var d : JsonUtils.loadToList(Path.of("resources/ExcelBinOutput/" + name + "ExcelConfigData.json"), ItemData.class))
                GameData.getItemDataMap().put(d.getId(),d);
        var method=GiveCommand.class.getDeclaredMethod("allInventoryItems",int.class,int.class,boolean.class,int.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked") var result=(List<GameItem>)method.invoke(null,1,90,true,1);
        var expected=new HashSet<Integer>();
        for(var d:GameData.getItemDataMap().values())
            if(d.getId()>0 && d.getItemType()!=null)
                expected.add(d.getId());
        assertEquals(expected,result.stream().map(GameItem::getItemId).collect(java.util.stream.Collectors.toSet()));
        assertTrue(result.size()>12000);
    }
}
