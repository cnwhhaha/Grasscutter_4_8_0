package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Native widget/UI regressions; placement expectations follow the user's v70 restoration. */
class WidgetGroundV72Test {
    static final String SCHEMA = "widget-ground-v72-4.8.pb";
    final WidgetPlacementV71Test env = new WidgetPlacementV71Test();

    @BeforeEach
    void setup() throws Exception {
        env.setup();
        env.router.registerPacketHandler(
                emu.grasscutter.server.packet.recv.HandlerGadgetInteractReq.class);
    }

    @AfterEach
    void cleanup() {
        env.cleanup();
    }

    Message packet(Class<? extends BasePacket> type, String name, int opcode) throws Exception {
        var original =
                env.player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var converted = Protocol48.outbound(original);
        assertNotNull(converted);
        assertEquals(opcode, converted.getOpcode());
        return DynamicMessage.parseFrom(
                schema(SCHEMA).findMessageTypeByName(name), converted.getData());
    }

    Message appearedGadget() throws Exception {
        var appear =
                packet(
                        PacketSceneEntityAppearNotify.class,
                        "LHNIPONJCPF",
                        Protocol48.opcode("SceneEntityAppearNotify"));
        return (Message) field((Message) ((List<?>) field(appear, 8)).get(0), 13);
    }

    Message cage() throws Exception {
        return (Message) field(packet(PacketWispCageDataNotify.class, "LEIFNKNOPIA", 23544), 11);
    }

    @ParameterizedTest
    @ValueSource(
            ints = {220006, 220017, 220021, 220026, 220042, 220047, 220064, 220080, 220088, 220098})
    void missingClientPlacementDoesNotGuessTheFootPosition(int material) throws Exception {
        env.player.rotation.setY(90);
        env.router.handle(
                env.session, 24229, new byte[0], env.raw("HHBJCMMJBHK", 5, material).toByteArray());
        assertNull(env.player.getWidgetGadgets48().find(material));
        assertTrue(env.player.scene.entities.isEmpty());
        assertEquals(3, env.player.inventory.getFirstItem(material).getCount());
    }

    @Test
    void shortcutWithoutLocationDoesNotPlaceTheTrapAtTheFeet() throws Exception {
        env.player.setWidgetId(220088);
        env.router.handle(env.session, 27030, new byte[0], new byte[0]);
        assertNull(env.player.getWidgetGadgets48().find(220088));
        assertTrue(env.player.scene.entities.isEmpty());
    }

    @Test
    void clientGroundHitKeepsItsHeightAndCreatorRotationInsteadOfUsingTheAvatarHeight()
            throws Exception {
        var pos = env.raw("BNLPFBMPCMG", 1, 12f, 2, 18.5f, 3, 32f);
        var rot = env.raw("BNLPFBMPCMG", 1, 5f, 2, 90f, 3, 3f);
        var location = env.raw("LGHOCLDKEEC", 4, pos, 9, rot);
        var creator = env.raw("LFIAPNCAMDM", 3, location, 14, 2);
        env.router.handle(
                env.session,
                24229,
                new byte[0],
                env.raw("HHBJCMMJBHK", 5, 220088, 2016, creator).toByteArray());
        var entity = env.player.getWidgetGadgets48().find(220088);
        assertEquals(18.5, entity.getPosition().getY());
        assertEquals(90, entity.getRotation().getY());
        assertEquals(0, ((Descriptors.EnumValueDescriptor) field(appearedGadget(), 5)).getNumber());
        assertEquals(18.5f, field((Message) field(cage(), 6), 2));
    }

    @Test
    void balloonRemainsAirborneInsteadOfBeingFlattenedIntoTheGround() throws Exception {
        var location = env.raw("LGHOCLDKEEC", 4, env.raw("BNLPFBMPCMG", 1, 10f, 2, 22f, 3, 33f));
        var creator = env.raw("LFIAPNCAMDM", 3, location, 14, 2);
        env.router.handle(
                env.session,
                24229,
                new byte[0],
                env.raw("HHBJCMMJBHK", 5, 220024, 2016, creator).toByteArray());
        var entity = env.player.getWidgetGadgets48().find(220024);
        assertEquals(22, entity.getPosition().getY());
        assertEquals(0, ((Descriptors.EnumValueDescriptor) field(appearedGadget(), 5)).getNumber());
    }

    @Test
    void placingTheTrapPublishesTheCreatedStateNeededByItsDialog() throws Exception {
        env.bag(220088);
        var data = cage();
        var entity = env.player.getWidgetGadgets48().find(220088);
        assertEquals(1, ((Descriptors.EnumValueDescriptor) field(data, 15)).getNumber());
        assertEquals(entity.getId(), field(data, 11));
        assertEquals(3, field(data, 14));
        assertEquals(10f, field((Message) field(data, 6), 1));
        assertEquals(31f, field((Message) field(data, 6), 3));
        assertEquals(0, field(data, 4));
        assertEquals(3, env.player.inventory.getFirstItem(220088).getCount());
    }

    @Test
    void widgetLoginSnapshotContainsTheSameTrapStateAndNoPrivateModelFields() throws Exception {
        env.bag(220088);
        env.player.packets.add(new PacketAllWidgetDataNotify(env.player));
        var all = packet(PacketAllWidgetDataNotify.class, "JNMPOGLGNAD", 24640);
        assertEquals(cage(), field(all, 1051));
        assertTrue(all.getUnknownFields().asMap().isEmpty());
        assertFalse(all.getUnknownFields().hasField(60002));
    }

    @Test
    void retractAndRecreateReplaceTheUiEntityIdAndSceneSyncKeepsTheData() throws Exception {
        env.bag(220088);
        int old = env.player.getWidgetGadgets48().find(220088).getId();
        var retract = env.raw("LFIAPNCAMDM", 7, old, 14, 1);
        env.router.handle(
                env.session,
                24229,
                new byte[0],
                env.raw("HHBJCMMJBHK", 5, 220088, 2016, retract).toByteArray());
        assertEquals(0, ((Descriptors.EnumValueDescriptor) field(cage(), 15)).getNumber());
        assertEquals(0, field(cage(), 11));
        env.bag(220088);
        int next = env.player.getWidgetGadgets48().find(220088).getId();
        assertNotEquals(old, next);
        assertEquals(next, field(cage(), 11));
        env.player.packets.clear();
        env.player.getWidgetGadgets48().sync();
        assertEquals(next, field(cage(), 11));
    }

    @Test
    void staleOrRemovedTrapDoesNotRemainUsableInTheDialog() throws Exception {
        env.bag(220088);
        env.player.getWidgetGadgets48().clear(env.player.scene);
        assertEquals(0, ((Descriptors.EnumValueDescriptor) field(cage(), 15)).getNumber());
        env.player.packets.add(new PacketAllWidgetDataNotify(env.player));
        var all = packet(PacketAllWidgetDataNotify.class, "JNMPOGLGNAD", 24640);
        assertFalse(all.hasField(all.getDescriptorForType().findFieldByNumber(1051)));
    }

    void clickTrap() throws Exception {
        var descriptor = schema(SCHEMA).findMessageTypeByName("OBPCEKINCLP");
        var request =
                DynamicMessage.newBuilder(descriptor)
                        .setField(descriptor.findFieldByNumber(7), 70500055)
                        .setField(
                                descriptor.findFieldByNumber(8),
                                env.player.getWidgetGadgets48().find(220088).getId())
                        .build();
        env.router.handle(
                env.session, Protocol48.opcode("GadgetInteractReq"), new byte[0], request.toByteArray());
    }

    @Test
    void clickingTheTrapRefreshesStateAndAcknowledgesTheUiWithoutGatheringIt() throws Exception {
        env.bag(220088);
        env.player.packets.clear();
        clickTrap();
        var reply =
                packet(
                        PacketGadgetInteractRsp.class, "NFLDDMGJNPB", Protocol48.opcode("GadgetInteractRsp"));
        assertEquals(0, field(reply, 10));
        assertEquals(15, ((Descriptors.EnumValueDescriptor) field(reply, 2)).getNumber());
        assertEquals(env.player.getWidgetGadgets48().find(220088).getId(), field(reply, 3));
        assertEquals(70500055, field(reply, 1));
        assertEquals(1, ((Descriptors.EnumValueDescriptor) field(cage(), 15)).getNumber());
        assertEquals(3, env.player.inventory.getFirstItem(220088).getCount());
        assertEquals(1, env.player.scene.entities.size());
    }

    @Test
    void aDistantPlayerCannotOpenTheTrapUi() throws Exception {
        env.bag(220088);
        env.player.packets.clear();
        env.player.position.setX(100);
        clickTrap();
        var reply =
                packet(
                        PacketGadgetInteractRsp.class, "NFLDDMGJNPB", Protocol48.opcode("GadgetInteractRsp"));
        assertNotEquals(0, field(reply, 10));
        assertTrue(env.player.packets.stream().noneMatch(PacketWispCageDataNotify.class::isInstance));
        assertNotNull(env.player.getWidgetGadgets48().find(220088));
    }

    @Test
    void anotherPlayersRequestCannotOpenTheOwnersTrapUi() throws Exception {
        env.bag(220088);
        env.player.packets.clear();
        var guest = allocate(WidgetPlacementV71Test.TestPlayer.class);
        guest.position = env.player.position.clone();
        guest.scene = env.player.scene;
        guest.packets = new java.util.ArrayList<>();
        env.session.player = guest;
        clickTrap();
        assertTrue(env.player.packets.isEmpty());
        assertTrue(guest.packets.stream().noneMatch(PacketWispCageDataNotify.class::isInstance));
        assertEquals(1, guest.packets.size());
        var converted = Protocol48.outbound(guest.packets.get(0));
        var reply =
                DynamicMessage.parseFrom(
                        schema(SCHEMA).findMessageTypeByName("NFLDDMGJNPB"), converted.getData());
        assertNotEquals(0, field(reply, 10));
    }
}
