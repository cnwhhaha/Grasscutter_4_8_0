package emu.grasscutter.game.activity;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.*;

import com.google.gson.Gson;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto48.FairyTalesToyMessages48.ToyPacket;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Wishlist lifecycle. No synthetic toys, completed gifts, or inventory grants. */
public final class FairyTalesToyExchange48 {
    private static final class Area { int id; List<Integer> toyIds; }
    private static final class Config { int maxWishTypes; List<Area> areas; }
    private static final Config CONFIG;
    private static final Set<Integer> TOYS;
    static {
        try (var input = FairyTalesToyExchange48.class.getResourceAsStream("/proto48/fairy-tales-toys.json")) {
            if (input == null) throw new IllegalStateException("Missing Fairy Tales toy config");
            CONFIG = new Gson().fromJson(new InputStreamReader(input, StandardCharsets.UTF_8), Config.class);
            var toys = new HashSet<Integer>();
            CONFIG.areas.forEach(area -> toys.addAll(area.toyIds));
            TOYS = Set.copyOf(toys);
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }
    private FairyTalesToyExchange48() {}

    private static PlayerActivityData data(Player player, int schedule) {
        if (player == null || player.getActivityManager() == null || schedule <= 0) return null;
        var manager = player.getActivityManager();
        var data = manager.getPlayerActivityDataMap().get(2032);
        var config = ActivityManager.getScheduleActivityConfigMap().get(schedule);
        return data != null && config != null && config.getActivityId() == 2032
                && manager.isActivityActive(2032) && manager.isActivityOpen(2032) ? data : null;
    }

    private static UnknownFieldSet.Field map(Map<Integer, Integer> values) {
        var result = UnknownFieldSet.Field.newBuilder();
        values.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                result.addLengthDelimited(UnknownFieldSet.newBuilder()
                        .addField(1, integerField(entry.getKey())).addField(2, integerField(entry.getValue()))
                        .build().toByteString()));
        return result.build();
    }

    public static ToyPacket getGiftStock(Player player, int schedule) {
        var data = data(player, schedule);
        var response = UnknownFieldSet.newBuilder().addField(4, integerField(data == null ? -1 : 0))
                .addField(13, integerField(schedule));
        if (data != null) {
            var stock = new HashMap<Integer,Integer>();
            if (player.getInventory() != null) for (var id : TOYS) {
                var item = player.getInventory().getItemById(id);
                int count = item == null ? 0 : item.getCount();
                if (count > 0) stock.put(id, count);
            }
            if (!stock.isEmpty()) response.addField(11, map(stock));
        }
        Grasscutter.getLogger().info("[FairyTalesToy] UID {} schedule {} get gift stock retcode {}",
                player.getUid(), schedule, data == null ? -1 : 0);
        return new ToyPacket("FairyTalesGetGiftStockRsp", response.build());
    }

    public static ToyPacket setWishes(Player player, UnknownFieldSet request) throws java.io.IOException {
        int schedule = integer(request, 1), retcode = 0;
        var data = data(player, schedule);
        var wishes = new HashMap<Integer, Integer>();
        for (var bytes : request.getField(5).getLengthDelimitedList()) {
            var entry = UnknownFieldSet.parseFrom(bytes);
            int id = integer(entry, 1), count = integer(entry, 2);
            if (!TOYS.contains(id) || count != 1) retcode = -1;
            wishes.put(id, count);
        }
        if (data == null || wishes.size() > CONFIG.maxWishTypes) retcode = -1;
        if (retcode == 0) {
            data.setFairyTalesToyWishes(schedule, wishes);
            var info = player.getActivityManager().getInfoProtoByActivityId(2032);
            if (info != null) player.sendPacket(new emu.grasscutter.server.packet.send.PacketActivityInfoNotify(info));
        }
        Grasscutter.getLogger().info("[FairyTalesToy] UID {} schedule {} set {} wish types retcode {}",
                player.getUid(), schedule, wishes.size(), retcode);
        return new ToyPacket("FairyTalesSetWishListRsp", UnknownFieldSet.newBuilder()
                .addField(1, integerField(schedule)).addField(5, integerField(retcode)).build());
    }

    public static ToyPacket friendWishes(Player player, int schedule) {
        var response = UnknownFieldSet.newBuilder().addField(11, integerField(schedule));
        var own = data(player, schedule);
        response.addField(13, integerField(own == null ? -1 : 0));
        if (own != null) {
            var entries = UnknownFieldSet.Field.newBuilder();
            for (var friendship : player.getFriendsList().getFriendsSnapshot()) {
                var friend = player.getServer().getPlayerByUid(friendship.getFriendId());
                var friendData = data(friend, schedule);
                if (friendData == null) continue;
                var wishes = friendData.getFairyTalesToyWishes(schedule);
                var entry = UnknownFieldSet.newBuilder().addField(4, integerField(friend.getUid()));
                entry.addField(8, messageField(com.google.protobuf.ByteString.copyFromUtf8(friend.getNickname())));
                var picture = friend.getProfilePicture();
                entry.addField(6, messageField(UnknownFieldSet.newBuilder()
                        .addField(1, integerField(picture.getAvatarId()))
                        .addField(2, integerField(picture.getCostumeId()))
                        .addField(3, integerField(picture.getHeadImageId())).build().toByteString()));
                if (!wishes.isEmpty()) entry.addField(7, map(wishes));
                entries.addLengthDelimited(entry.build().toByteString());
            }
            var list = entries.build();
            if (!list.getLengthDelimitedList().isEmpty()) response.addField(4, list);
        }
        return new ToyPacket("FairyTalesGetFriendWishListRsp", response.build());
    }

    /** No pre-existing inbox is stored by this server; never fabricate received gifts. */
    public static ToyPacket receivedGifts(Player player, int schedule) {
        return new ToyPacket("FairyTalesGetRecvGiftListRsp", UnknownFieldSet.newBuilder()
                .addField(10, integerField(schedule)).addField(15, integerField(data(player, schedule) == null ? -1 : 0))
                .build());
    }
}
