package emu.grasscutter.game.inventory;

import java.util.*;

/** Check a complete reward before changing either inventory or the claimed flag. */
public final class InventoryCapacity50 {
    private InventoryCapacity50() {}
    public static boolean canReceive(Inventory inventory,Collection<GameItem> items) {
        var counts=new HashMap<Integer,Long>();var slots=new HashMap<InventoryTab,Integer>();
        for(var item:items) {
            if(item==null||item.getItemData()==null||item.getCount()<=0)return false;
            if(item.getItemType()==ItemType.ITEM_VIRTUAL)continue;
            var tab=inventory.getInventoryTab(item.getItemType());if(tab==null)return false;
            long count=counts.merge(item.getItemId(),(long)item.getCount(),Long::sum);
            if(item.getItemType()==ItemType.ITEM_MATERIAL || item.getItemType()==ItemType.ITEM_FURNITURE) {
                if(count+tab.getItemCountById(item.getItemId())>item.getItemData().getInventoryStackLimit())return false;
                if(count==item.getCount()&&tab.getItemById(item.getItemId())==null)slots.merge(tab,1,Integer::sum);
            } else slots.merge(tab,item.getCount(),Integer::sum);
        }
        return slots.entrySet().stream().allMatch(entry -> (long)entry.getKey().getSize()+entry.getValue()<=entry.getKey().getMaxCapacity());
    }
}
