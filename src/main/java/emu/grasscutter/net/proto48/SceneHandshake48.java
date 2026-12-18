package emu.grasscutter.net.proto48;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import java.io.IOException;
import java.util.Map;

/**
 * Checks the scene token and orders the Ready -> Init -> Done exchange. The
 * request identities were confirmed by the local client's v4 exchange.
 */
public final class SceneHandshake48 {
    public enum Stage { READY, INIT, DONE }
    private static final Map<Integer, Integer> TOKEN_FIELDS = Map.of(3164, 13, 2166, 11, 22854, 8);
    private static final Map<Integer, Stage> STAGES = Map.of(
            2166, Stage.READY, 22854, Stage.INIT, 3164, Stage.DONE);
    private int token;
    private int completed;

    public static boolean isSceneRequest(int opcode) {
        return TOKEN_FIELDS.containsKey(opcode);
    }

    public Stage stage(int opcode, byte[] payload, int expectedToken) throws IOException {
        Integer field = TOKEN_FIELDS.get(opcode);
        if (field == null || expectedToken == 0) return null;
        var fields = UnknownFieldSet.parseFrom(payload);
        var values = fields.getField(field).getVarintList();
        if (fields.asMap().size() != 1 || values.size() != 1 || values.get(0) != Integer.toUnsignedLong(expectedToken)) return null;
        if (token != expectedToken) {
            token = expectedToken;
            completed = 0;
        }
        var stage = STAGES.get(opcode);
        return stage.ordinal() <= completed ? stage : null;
    }

    public void complete(Stage stage) {
        if (stage.ordinal() == completed) completed++;
    }

    public void handle(GameSession session, int opcode, byte[] header, byte[] payload) throws Exception {
        if (session.getPlayer() == null) return;
        Stage stage = stage(opcode, payload, session.getPlayer().getEnterSceneToken());
        if (stage == null) return;
        boolean repeated = stage.ordinal() < completed;
        Grasscutter.getLogger().info("4.8 scene {} request (cmd={}, repeat={})", stage, opcode, repeated);
        if (repeated) {
            switch (stage) {
                case READY -> {
                    session.send(new PacketEnterScenePeerNotify(session.getPlayer()));
                    session.send(new PacketEnterSceneReadyRsp(session.getPlayer()));
                }
                case INIT -> session.send(new PacketSceneInitFinishRsp(session.getPlayer()));
                case DONE -> session.send(new PacketEnterSceneDoneRsp(session.getPlayer()));
            }
        } else {
            switch (stage) {
                case READY -> new HandlerEnterSceneReadyReq().handle(session, header, new byte[0]);
                case INIT -> new HandlerSceneInitFinishReq().handle(session, header, new byte[0]);
                case DONE -> new HandlerEnterSceneDoneReq().handle(session, header, new byte[0]);
            }
            complete(stage);
        }
    }
}
