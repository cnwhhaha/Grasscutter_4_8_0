package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.DynamicMessage;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.GadgetData;
import emu.grasscutter.game.player.PortableAnchor;
import emu.grasscutter.net.proto.AnchorPointDataNotifyOuterClass.AnchorPointDataNotify;
import emu.grasscutter.server.packet.send.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PortableAnchorV68Test {
    private final RewardButtonsV64Test env = new RewardButtonsV64Test();

    @BeforeEach
    void setup() throws Exception {
        env.setup();
        GameData.getGadgetDataMap()
                .put(
                        70500004,
                        RewardButtonsV64Test.JSON.fromJson(
                                "{\"id\":70500004,\"type\":\"Gadget\",\"jsonName\":\"SceneObj_Toys_PortableTeleport\"}",
                                GadgetData.class));
        env.anchorItem(2);
        env.place(true);
        env.player.getPortableAnchor().setId(93);
        env.player.packets.clear();
    }

    @AfterEach
    void restore() {
        env.restore();
    }

    private DynamicMessage nativeClick(int operation, int id) throws Exception {
        env.player.packets.clear();
        // Native 4.8 ELOPKNDNFJI tags 10/13; do not build from the server's enum assumptions.
        // GAGCGPCEAAO's teleport flow sends op 1; its successful op-2 receiver removes the entry.
        byte[] bytes = {0x50, (byte) operation, 0x68, (byte) id};
        env.router.handle(env.session, 7589, new byte[0], bytes);
        return env.reply(PacketAnchorPointOpRsp.class, 7455, "EACDCBBKOOC");
    }

    private void assertNoEmptyMapSnapshot() throws Exception {
        for (var packet : env.player.packets) {
            if (packet instanceof PacketAnchorPointDataNotify) {
                assertEquals(
                        1, AnchorPointDataNotify.parseFrom(packet.getData()).getAnchorPointListCount());
            }
        }
    }

    @Test
    void nativeTeleportKeepsAnchorAcrossRepeatedUsesAndReload() throws Exception {
        var item = env.player.inventory.getFirstItem(220005);
        var anchor = env.player.getPortableAnchor();
        int endTime = anchor.getEndTime();
        for (int i = 0; i < 3; i++) {
            var reply = nativeClick(1, 93);
            assertEquals(0, field(reply, 4));
            assertEquals(1, field(reply, 12));
            assertEquals(93, field(reply, 3));
            assertEquals(i + 1, env.player.world.transfers);
            assertNotNull(env.player.getPortableAnchor());
            assertEquals(93, env.player.getPortableAnchor().getId());
            assertEquals(endTime, env.player.getPortableAnchor().getEndTime());
            assertEquals(1, env.player.getPortableAnchorData().size());
            assertEquals(1, item.getCount());
            assertNoEmptyMapSnapshot();
            env.player.setPortableAnchor(
                    RewardButtonsV64Test.JSON.fromJson(
                            RewardButtonsV64Test.JSON.toJson(env.player.getPortableAnchor()),
                            PortableAnchor.class));
        }
        assertEquals(1, env.player.saves, "Teleport must not delete or resave the anchor as removed");
    }

    @Test
    void nativeRemoveClearsMapAndEntityAndPersistsRemoval() throws Exception {
        assertEquals(1, env.player.scene.entities.size());
        var reply = nativeClick(2, 93);
        assertEquals(0, field(reply, 4));
        assertEquals(2, field(reply, 12));
        assertNull(env.player.getPortableAnchor());
        assertEquals(0, env.player.world.transfers);
        assertTrue(env.player.scene.entities.isEmpty());
        assertEquals(2, env.player.saves);
        var packet =
                env.player.packets.stream()
                        .filter(PacketAnchorPointDataNotify.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        assertEquals(0, AnchorPointDataNotify.parseFrom(packet.getData()).getAnchorPointListCount());
    }

    @Test
    void rejectedTransferKeepsTheAnchorAndItsMapEntry() throws Exception {
        var anchor = env.player.getPortableAnchor();
        env.player.world.allowTransfer = false;
        assertEquals(553, field(nativeClick(1, 93), 4));
        assertSame(anchor, env.player.getPortableAnchor());
        assertEquals(1, env.player.getPortableAnchorData().size());
        assertEquals(1, env.player.scene.entities.size());
        assertEquals(1, env.player.saves);
        assertNoEmptyMapSnapshot();
    }

    @Test
    void multiplayerRestrictionKeepsTheAnchorAvailableForLaterUse() throws Exception {
        var anchor = env.player.getPortableAnchor();
        env.player.world.mp = true;
        assertEquals(553, field(nativeClick(1, 93), 4));
        assertSame(anchor, env.player.getPortableAnchor());
        assertEquals(0, env.player.world.transfers);
        assertNoEmptyMapSnapshot();
        env.player.world.mp = false;
        assertEquals(0, field(nativeClick(1, 93), 4));
        assertSame(anchor, env.player.getPortableAnchor());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void stalePointIdDoesNotRemoveTheCurrentAnchor(int operation) throws Exception {
        var anchor = env.player.getPortableAnchor();
        assertEquals(676, field(nativeClick(operation, 92), 4));
        assertSame(anchor, env.player.getPortableAnchor());
        assertEquals(0, env.player.world.transfers);
        assertEquals(1, env.player.saves);
        assertNoEmptyMapSnapshot();
    }

    @Test
    void unknownOperationDoesNotTeleportOrDelete() throws Exception {
        var anchor = env.player.getPortableAnchor();
        assertEquals(553, field(nativeClick(3, 93), 4));
        assertSame(anchor, env.player.getPortableAnchor());
        assertEquals(0, env.player.world.transfers);
        assertEquals(1, env.player.saves);
        assertNoEmptyMapSnapshot();
    }
}
