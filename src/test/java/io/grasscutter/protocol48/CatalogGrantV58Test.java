package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;

import com.google.gson.Gson;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.ItemUseAction.*;
import emu.grasscutter.game.props.ItemUseOp;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.server.packet.send.PacketStoreItemChangeNotify;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;

class CatalogGrantV58Test {
    @BeforeAll static void initializeServerConfig(){emu.grasscutter.Grasscutter.getConfig();}
    static class SavedItem extends GameItem {
        int saves;
        SavedItem(ItemData data,int count){super(data,count);}
        @Override public void save(){saves++;}
    }
    public static class TestPlayer extends Player {
        Inventory inventory;PlayerCodex codex;List<BasePacket> packets;Set<Integer> namecards;
        @Override public Inventory getInventory(){return inventory;}
        @Override public PlayerCodex getCodex(){return codex;}
        @Override public void sendPacket(BasePacket p){packets.add(p);}
        @Override public void addNameCard(int id){namecards.add(id);}
        @Override public void addFlycloak(int id){}
        @Override public void addCostume(int id){}
    }
    static class Codex extends PlayerCodex {
        @Override public void checkAddedItem(GameItem item){}
    }
    Map<Integer,ItemData> backup;
    @BeforeEach void setup(){backup=new HashMap<>(GameData.getItemDataMap());GameData.getItemDataMap().clear();}
    @AfterEach void restore(){GameData.getItemDataMap().clear();GameData.getItemDataMap().putAll(backup);}
    ItemData data(int id,String type,String material,boolean automatic) {
        var d=new Gson().fromJson("{\"id\":"+id+",\"itemType\":\""+type+"\",\"materialType\":\""+material+"\",\"useOnGain\":"+automatic+"}",ItemData.class);
        GameData.getItemDataMap().put(id,d);return d;
    }
    TestPlayer player() throws Exception {
        var p=allocate(TestPlayer.class);p.setUid(3333);p.codex=new Codex();p.packets=new ArrayList<>();p.namecards=new HashSet<>();
        p.inventory=new Inventory(p);return p;
    }
    @Test void hiddenCardsTestChestsAndDisplayEntriesAreStoredWithoutExecutingTheirEffects() throws Exception {
        var p=player();var items=new ArrayList<GameItem>();
        items.add(new SavedItem(data(1003,"ITEM_MATERIAL","MATERIAL_AVATAR",true),3));
        items.add(new SavedItem(data(3009,"ITEM_MATERIAL","MATERIAL_CHEST",true),3));
        items.add(new SavedItem(data(220050,"ITEM_MATERIAL","MATERIAL_WIDGET",false),3));
        items.add(new SavedItem(data(987654,"ITEM_DISPLAY","MATERIAL_NONE",false),3));
        items.add(new SavedItem(data(987655,"ITEM_NONE","MATERIAL_NONE",false),3));
        items.add(new SavedItem(data(305,"ITEM_VIRTUAL","MATERIAL_NONE",false),3));
        for(var item:items) set(item.getItemData(),ItemData.class,"itemUseActions",List.of(new ItemUseAction(){
            @Override public ItemUseOp getItemUseOp(){return ItemUseOp.ITEM_USE_GAIN_AVATAR;}
            @Override public boolean useItem(UseItemParams params){fail("Catalog grant must not trigger test rewards/avatars");return false;}
        }));
        p.inventory.addCatalogItems(items);
        assertEquals(6,p.inventory.getItems().size());
        for(var item:items){assertEquals(3,p.inventory.getItemCountById(item.getItemId()));assertEquals(1,((SavedItem)item).saves);}
        assertInstanceOf(PacketStoreItemChangeNotify.class,p.packets.get(0));
        p.inventory.addCatalogItems(List.of(new SavedItem(GameData.getItemDataMap().get(3009),2)));
        assertEquals(5,p.inventory.getItemCountById(3009));assertEquals(6,p.inventory.getItems().size());
    }
    @Test void cosmeticUnlocksStillWorkWhileTheirItemEntryIsRetained() throws Exception {
        var p=player();var d=data(210001,"ITEM_MATERIAL","MATERIAL_NAMECARD",true);
        set(d,ItemData.class,"itemUseActions",List.of(new ItemUseGainNameCard(new String[0])));
        p.inventory.addCatalogItems(List.of(new SavedItem(d,2)));
        assertTrue(p.namecards.contains(210001));assertEquals(2,p.inventory.getItemCountById(210001));
    }
    @Test void completeLocalCatalogKeepsEveryEntryThatIsNotAPlayerProperty() throws Exception {
        var p=player();var entries=new ArrayList<GameItem>();var expected=new HashSet<Integer>();
        // These ten virtual definitions update player properties/experience, rather than bag rows.
        var properties=Set.of(101,102,105,106,107,121,201,202,203,204);
        for(var name:List.of("Material","Weapon","Reliquary","HomeWorldFurniture"))
            for(var d:JsonUtils.loadToList(Path.of("resources/ExcelBinOutput/"+name+"ExcelConfigData.json"),ItemData.class)){
                d.onLoad();GameData.getItemDataMap().put(d.getId(),d);
                if(properties.contains(d.getId()))continue;
                expected.add(d.getId());entries.add(new SavedItem(d,1));
            }
        p.inventory.addCatalogItems(entries);
        assertEquals(expected,p.inventory.getItems().values().stream().map(GameItem::getItemId).collect(java.util.stream.Collectors.toSet()));
        assertTrue(expected.size()>13_000);
        for(var id:List.of(1003,3009,220050,11101))assertEquals(1,p.inventory.getItemCountById(id));
    }
}
