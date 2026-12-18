package emu.grasscutter.game.activity;

import com.google.gson.JsonParser;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo;
import emu.grasscutter.net.proto.PhotoActivityDetailInfoOuterClass.PhotoActivityDetailInfo;
import emu.grasscutter.net.proto.PhotoPosDataOuterClass.PhotoPosData;
import emu.grasscutter.net.proto.GroupLinkBundleOuterClass.GroupLinkBundle;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.server.packet.send.PacketGroupLinkAllNotify;
import emu.grasscutter.utils.helpers.DateHelper;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Dew-Kissed Chapter's native 4.8 position list and real prerequisite conditions. */
public final class PhotographActivity48 {
    private record Position(int id, int openDay, int groupLinkId, int sceneId, int hintRadius) {}
    private static final List<Position> POSITIONS = load();
    private PhotographActivity48() {}

    private static List<Position> load() {
        var result = new ArrayList<Position>();
        try (var input = PhotographActivity48.class.getResourceAsStream("/proto48/photograph-5201.json")) {
            if (input == null) throw new IllegalStateException("Missing photo positions");
            for (var element : JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonArray()) {
                var row = element.getAsJsonObject();
                result.add(new Position(row.get("id").getAsInt(), row.get("openDay").getAsInt(),
                        row.get("groupLinkId").getAsInt(), row.get("sceneID").getAsInt(),
                        row.get("hintRadius").getAsInt()));
            }
            return List.copyOf(result);
        } catch (java.io.IOException exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static void attach(ActivityInfo.Builder info, ActivityConfigItem config, ActivityConditionExecutor conditions) {
        var detail = PhotoActivityDetailInfo.newBuilder();
        for (var row : POSITIONS) {
            long openTime = Integer.toUnsignedLong(DateHelper.getUnixTime(config.getBeginTime()))
                    + (row.openDay() - 1L) * 86400L;
            detail.addPhotoPosDataList(PhotoPosData.newBuilder().setPosId(row.id())
                    .setOpenTime((int) openTime).setIsOpen(conditions.meetsCondition(5201000 + row.openDay())));
        }
        info.setPhotoInfo(detail);
    }

    /** The location button resolves a group-link bundle to a scene before opening the map. */
    public static void sendNavigation(Player player, ActivityManager manager) {
        if (!manager.getPlayerActivityDataMap().containsKey(5201)
                || !manager.isActivityActive(5201) || !manager.isActivityOpen(5201)) return;
        var info = manager.getInfoProtoByActivityId(5201);
        if (info == null || info.getIsFinished()) return;
        var open = new HashSet<Integer>();
        info.getPhotoInfo().getPhotoPosDataListList().stream().filter(PhotoPosData::getIsOpen)
                .forEach(position -> open.add(position.getPosId()));
        var bundles = new ArrayList<GroupLinkBundle>();
        for (var position : POSITIONS) {
            if (!open.contains(position.id())) continue;
            // The scene association removes the native map button's scene-0 failure.
            // Original worktop centers are unavailable in the installed resources.
            // Omit them instead of publishing guessed destinations; exact positioning
            // remains unsupported in this partial compatibility repair.
            bundles.add(GroupLinkBundle.newBuilder().setBundleId(position.groupLinkId())
                    .setSceneId(position.sceneId()).setRadius(position.hintRadius()).build());
        }
        if (!bundles.isEmpty()) player.sendPacket(new PacketGroupLinkAllNotify(bundles));
    }
}
