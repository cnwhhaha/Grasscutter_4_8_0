package emu.grasscutter.server.packet.send;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.mail.Mail;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.EquipParamOuterClass;
import emu.grasscutter.net.proto.GetMailItemRspOuterClass.GetMailItemRsp;
import java.util.*;
import java.util.stream.Collectors;

public class PacketGetMailItemRsp extends BasePacket {

    public PacketGetMailItemRsp(Player player, List<Integer> mailList) {
        super(PacketOpcodes.GetMailItemRsp);
        List<Mail> claimedMessages = new ArrayList<>();
        List<EquipParamOuterClass.EquipParam> claimedItems = new ArrayList<>();

        GetMailItemRsp.Builder proto = GetMailItemRsp.newBuilder();

        synchronized (player) {
            var rewards = new ArrayList<GameItem>();
            for (int mailId : new LinkedHashSet<>(mailList)) {
                Mail message = player.getMail(mailId);
                if (message == null
                        || message.isAttachmentGot
                        || message.expireTime <= System.currentTimeMillis() / 1000L
                        || message.itemList == null
                        || message.itemList.isEmpty()) continue;
                var items = new ArrayList<GameItem>();
                boolean valid = true;
                for (var attachment : message.itemList) {
                    var data = GameData.getItemDataMap().get(attachment.itemId);
                    if (data == null || attachment.itemCount <= 0 || attachment.itemLevel < 0) {
                        valid = false;
                        break;
                    }
                    var item = new GameItem(data, attachment.itemCount);
                    item.setLevel(Math.max(1, attachment.itemLevel));
                    item.setPromoteLevel(GameItem.getMinPromoteLevel(item.getLevel()));
                    items.add(item);
                }
                if (!valid) continue;
                rewards.addAll(items);
                claimedMessages.add(message);
            }
            if (!emu.grasscutter.game.inventory.InventoryCapacity50.canReceive(
                    player.getInventory(), rewards)) {
                proto.setRetcode(
                        emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_ITEM_EXCEED_LIMIT_VALUE);
                claimedMessages.clear();
            } else {
                player.getInventory().addItems(rewards, ActionReason.MailAttachment);
                for (var item : rewards)
                    claimedItems.add(
                            EquipParamOuterClass.EquipParam.newBuilder()
                                    .setItemId(item.getItemId())
                                    .setItemNum(item.getCount())
                                    .setItemLevel(item.getLevel())
                                    .setPromoteLevel(item.getPromoteLevel())
                                    .build());
                for (var message : claimedMessages) {
                    message.isAttachmentGot = true;
                    player.replaceMailByIndex(player.getMailId(message), message);
                }
                if (!claimedMessages.isEmpty()) player.save();
            }
        }

        proto.addAllMailIdList(
                claimedMessages.stream().map(player::getMailId).collect(Collectors.toList()));
        proto.addAllItemList(claimedItems);

        this.setData(proto.build());
        player.sendPacket(
                new PacketMailChangeNotify(
                        player, claimedMessages)); // For some reason you have to also send the MailChangeNotify
        // packet
    }
}
