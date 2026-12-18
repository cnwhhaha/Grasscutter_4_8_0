package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.BuffData;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.Electrograna48;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.ServerBuffChangeNotifyOuterClass.ServerBuffChangeNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;

class ElectrogranaV57Test {
    public static class TestPlayer extends Player {
        Scene scene;
        List<BasePacket> packets;

        @Override
        public Scene getScene() {
            return scene;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }
    }

    Map<Integer, BuffData> saved;
    TestPlayer player;
    EntityGadget bough;

    @BeforeEach
    void setup() throws Exception {
        saved = new HashMap<>(GameData.getBuffDataMap());
        for (var buff :
                JsonUtils.loadToList(
                        Path.of("resources/ExcelBinOutput/BuffExcelConfigData.json"), BuffData.class)) {
            if (buff.getId() >= 500301 && buff.getId() <= 500315) {
                buff.onLoad();
                GameData.getBuffDataMap().put(buff.getId(), buff);
            }
        }
        player = allocate(TestPlayer.class);
        player.scene = allocate(Scene.class);
        player.packets = new ArrayList<>();
        set(player, Player.class, "position", new Position());
        var team = allocate(TeamManager.class);
        set(team, TeamManager.class, "avatars", new ArrayList<EntityAvatar>());
        set(player, Player.class, "teamManager", team);
        set(player, Player.class, "buffManager", new PlayerBuffManager(player));
        bough = allocate(EntityGadget.class);
        set(bough, EntityGadget.class, "gadgetId", 70330064);
        set(bough, EntityGadget.class, "interactEnabled", true);
        set(bough, GameEntity.class, "id", 0x04000012);
        set(bough, GameEntity.class, "scene", player.scene);
        set(bough, EntityBaseGadget.class, "position", new Position(2, 0, 2));
        set(bough, GameEntity.class, "globalAbilityValues", new HashMap<String, Float>());
    }

    @AfterEach
    void restore() {
        GameData.getBuffDataMap().clear();
        GameData.getBuffDataMap().putAll(saved);
    }

    @Test
    void summonGrantsRealTeamBuffAndKeepsBoughReusable() throws Exception {
        assertTrue(Electrograna48.interact(player, bough, GadgetInteractReq.getDefaultInstance()));
        assertTrue(player.getBuffManager().hasBuff(53));
        var packet =
                player.packets.stream()
                        .filter(p -> p.getClass().getSimpleName().equals("PacketServerBuffChangeNotify"))
                        .findFirst()
                        .orElseThrow();
        var model = ServerBuffChangeNotify.parseFrom(packet.getData());
        assertEquals(500301, model.getServerBuffList(0).getServerBuffId());
        assertEquals(2, model.getServerBuffList(0).getServerBuffType());
        var wire = Protocol48.outbound(packet);
        assertEquals(28179, wire.getOpcode());
        var nativeMessage = parse("home-interactions-4.8.pb", "JJMENBLPOHM", wire.getData());
        assertEquals(1, ((List<?>) field(nativeMessage, 3)).size());
        assertTrue(Electrograna48.interact(player, bough, GadgetInteractReq.getDefaultInstance()));
        assertTrue(bough.isAlive());
    }

    @Test
    void authoredChainLevelSelectsCorrespondingBuff() {
        bough.getGlobalAbilityValues().put("_GADGET_CHAIN_LEVEL", 15f);
        assertTrue(Electrograna48.interact(player, bough, GadgetInteractReq.getDefaultInstance()));
        var packet =
                player.packets.stream()
                        .filter(p -> p.getClass().getSimpleName().equals("PacketServerBuffChangeNotify"))
                        .findFirst()
                        .orElseThrow();
        assertDoesNotThrow(
                () ->
                        assertEquals(
                                500315,
                                ServerBuffChangeNotify.parseFrom(packet.getData())
                                        .getServerBuffList(0)
                                        .getServerBuffId()));
    }

    @Test
    void disabledOrRemoteBoughCannotGrantBuff() throws Exception {
        set(bough, EntityGadget.class, "state", 202);
        Electrograna48.interact(player, bough, GadgetInteractReq.getDefaultInstance());
        assertFalse(player.getBuffManager().hasBuff(53));
        set(bough, EntityGadget.class, "state", 0);
        set(bough, EntityBaseGadget.class, "position", new Position(200, 0, 0));
        Electrograna48.interact(player, bough, GadgetInteractReq.getDefaultInstance());
        assertFalse(player.getBuffManager().hasBuff(53));
        assertFalse(
                Electrograna48.isBough(70290094)); // Sacred Sakura offerings are a separate interaction.
    }
}
