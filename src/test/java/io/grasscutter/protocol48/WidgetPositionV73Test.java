package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.net.proto.QuickUseWidgetRspOuterClass.QuickUseWidgetRsp;
import emu.grasscutter.server.packet.send.PacketQuickUseWidgetRsp;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WidgetPositionV73Test {
    final WidgetPlacementV71Test env = new WidgetPlacementV71Test();

    @BeforeEach
    void setup() throws Exception {
        env.setup();
    }

    @AfterEach
    void cleanup() {
        env.cleanup();
    }

    // Also run these two cases against the preserved v70 JAR: compare actual handler output,
    // not a guessed interpretation of the older source or an equal-tag protocol round-trip.
    @ParameterizedTest
    @ValueSource(ints = {220026, 220047})
    void v70SupportedWidgetsKeepTheExactClientPointAndDefaultBornType(int material) throws Exception {
        var location =
                env.raw(
                        "LGHOCLDKEEC",
                        4,
                        env.raw("BNLPFBMPCMG", 1, 12f, 2, 18.5f, 3, 32f),
                        9,
                        env.raw("BNLPFBMPCMG", 1, 5f, 2, 90f, 3, 3f));
        var creator = env.raw("LFIAPNCAMDM", 3, location, 14, 2);
        env.router.handle(
                env.session,
                24229,
                new byte[0],
                env.raw("HHBJCMMJBHK", 5, material, 2016, creator).toByteArray());
        assertEquals(1, env.player.scene.entities.size());
        var entity = env.player.scene.entities.values().iterator().next();
        assertEquals(12, entity.getPosition().getX());
        assertEquals(18.5, entity.getPosition().getY());
        assertEquals(32, entity.getPosition().getZ());
        assertEquals(5, entity.getRotation().getX());
        assertEquals(90, entity.getRotation().getY());
        assertEquals(3, entity.getRotation().getZ());
        assertEquals(0, entity.toProto().getGadget().getBornTypeValue());
    }

    @Test
    void rootPlacementPointKeepsItsHeightWithoutAnAvatarRelativeOffset() throws Exception {
        var location = env.raw("LGHOCLDKEEC", 4, env.raw("BNLPFBMPCMG", 1, 11f, 2, 19f, 3, 32f));
        env.router.handle(
                env.session,
                24229,
                new byte[0],
                env.raw("HHBJCMMJBHK", 5, 220088, 29, location).toByteArray());
        var entity = env.player.getWidgetGadgets48().find(220088);
        assertNotNull(entity);
        assertEquals(11, entity.getPosition().getX());
        assertEquals(19, entity.getPosition().getY());
        assertEquals(32, entity.getPosition().getZ());
    }

    @Test
    void missingShortcutPointDoesNotReplaceAnExistingTrapOrConsumeItems() throws Exception {
        env.bag(220088);
        var original = env.player.getWidgetGadgets48().find(220088);
        env.player.setWidgetId(220088);
        env.router.handle(env.session, 27030, new byte[0], new byte[0]);
        assertSame(original, env.player.getWidgetGadgets48().find(220088));
        assertEquals(1, env.player.scene.entities.size());
        assertEquals(3, env.player.inventory.getFirstItem(220088).getCount());
        var response =
                env.player.packets.stream()
                        .filter(PacketQuickUseWidgetRsp.class::isInstance)
                        .reduce((a, b) -> b)
                        .orElseThrow();
        assertNotEquals(0, QuickUseWidgetRsp.parseFrom(response.getData()).getRetcode());
    }
}
