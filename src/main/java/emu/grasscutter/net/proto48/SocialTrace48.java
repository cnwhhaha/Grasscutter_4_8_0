package emu.grasscutter.net.proto48;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.server.game.GameSession;
import java.io.IOException;
import java.util.*;

/** Limited social diagnostics: numeric IDs, result codes and delivery state only. */
public final class SocialTrace48 {
    private static final Set<String> NAMES =
            Set.of(
                    "AskAddFriendReq",
                    "AskAddFriendRsp",
                    "AskAddFriendNotify",
                    "DealAddFriendReq",
                    "DealAddFriendRsp",
                    "GetPlayerAskFriendListReq",
                    "GetPlayerAskFriendListRsp",
                    "GetPlayerFriendListReq",
                    "GetPlayerFriendListRsp",
                    "PlayerApplyEnterMpReq",
                    "PlayerApplyEnterMpRsp",
                    "PlayerApplyEnterMpNotify",
                    "PlayerApplyEnterMpResultReq",
                    "PlayerApplyEnterMpResultRsp",
                    "PlayerApplyEnterMpResultNotify");
    private static final Map<Integer, String> COMMANDS = commands();

    private SocialTrace48() {}

    private static Map<Integer, String> commands() {
        var result = new HashMap<Integer, String>();
        for (var name : NAMES) {
            int opcode = Protocol48.opcode(name);
            if (opcode > 1) result.put(opcode, name);
        }
        return Map.copyOf(result);
    }

    public static void received(GameSession session, int opcode, byte[] payload, String handler) {
        var name = COMMANDS.get(opcode);
        if (name == null) return;
        Grasscutter.getLogger()
                .info(
                        "[Social48] RECV uid={} {} cmd={} state={} handler={} {}",
                        uid(session),
                        name,
                        opcode,
                        session.getState(),
                        handler,
                        summary(name, payload));
    }

    public static void delivery(
            GameSession session, String sourceName, int opcode, byte[] payload, String status) {
        String name = sourceName.startsWith("Packet") ? sourceName.substring(6) : sourceName;
        if (!NAMES.contains(name)) return;
        Grasscutter.getLogger()
                .info(
                        "[Social48] SEND uid={} {} cmd={} status={} {}",
                        uid(session),
                        name,
                        opcode,
                        status,
                        summary(name, payload));
    }

    public static void cancelled(GameSession session, int opcode) {
        var name = COMMANDS.get(opcode);
        if (name != null)
            Grasscutter.getLogger()
                    .info("[Social48] CANCEL uid={} {} cmd={}", uid(session), name, opcode);
    }

    private static int uid(GameSession session) {
        return session.getPlayer() == null ? 0 : session.getPlayer().getUid();
    }

    private static String summary(String name, byte[] payload) {
        try {
            var fields = UnknownFieldSet.parseFrom(payload == null ? new byte[0] : payload);
            var values = new LinkedHashMap<String, Object>();
            for (var entry : fields.asMap().entrySet()) {
                // Never write strings, packet bodies, names, signatures or authentication data.
                var numbers = entry.getValue().getVarintList();
                if (!numbers.isEmpty()) values.put("tag" + entry.getKey(), numbers);
            }
            int briefTag =
                    switch (name) {
                        case "AskAddFriendNotify" -> 8;
                        case "GetPlayerAskFriendListRsp" -> 7;
                        case "GetPlayerFriendListRsp" -> 11;
                        case "PlayerApplyEnterMpNotify" -> 15;
                        default -> 0;
                    };
            if (briefTag != 0) {
                var briefs = fields.getField(briefTag).getLengthDelimitedList();
                values.put("playerCount", briefs.size());
                var ids = new ArrayList<Long>();
                for (var brief : briefs.subList(0, Math.min(10, briefs.size()))) {
                    var list = UnknownFieldSet.parseFrom(brief).getField(1).getVarintList();
                    if (!list.isEmpty()) ids.add(list.get(0));
                }
                values.put("playerUids", ids);
            }
            return values.toString();
        } catch (IOException exception) {
            return "invalid-protobuf";
        }
    }
}
