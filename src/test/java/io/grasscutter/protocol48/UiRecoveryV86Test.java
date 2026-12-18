package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.mail.Mail;
import emu.grasscutter.game.managers.SatiationManager;
import emu.grasscutter.game.managers.stamina.StaminaManager;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.net.proto.AvatarDieAnimationEndRspOuterClass.AvatarDieAnimationEndRsp;
import emu.grasscutter.net.proto.AvatarFightPropUpdateNotifyOuterClass.AvatarFightPropUpdateNotify;
import emu.grasscutter.net.proto.AvatarLifeStateChangeNotifyOuterClass.AvatarLifeStateChangeNotify;
import emu.grasscutter.net.proto.PlayerDieTypeOuterClass.PlayerDieType;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UiRecoveryV86Test {
    static final String SCHEMA = "ui-v86-4.8.pb";

    public static class MailPlayer extends Player {
        List<Mail> inbox;

        @Override
        public int getUid() {
            return 3333;
        }

        @Override
        public List<Mail> getAllMail() {
            return inbox;
        }

        @Override
        public int getMailId(Mail mail) {
            return inbox.indexOf(mail) + 1;
        }
    }

    public static class MemoryAvatar extends Avatar {
        int saves;

        @Override
        public void save() {
            saves++;
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void allMailboxVariantsFinishTheirSinglePacket(int variant) throws Exception {
        var player = allocate(MailPlayer.class);
        player.inbox = new ArrayList<>();
        if (variant == 1) {
            player.inbox.add(mail(1, 1000));
            player.inbox.add(mail(1, -1000));
            player.inbox.add(mail(3, 1000));
        }
        var wire = Protocol48.outbound(new PacketGetAllMailResultNotify(player, variant == 2));
        assertNotNull(wire);
        assertEquals(21064, wire.getOpcode());
        var packet = parse(SCHEMA, "AJOOOCKCDKP", wire.getData());
        assertEquals(1, field(packet, 12)); // total packet count
        assertEquals(1, field(packet, 7)); // consumer indexes this value minus one
        assertEquals(variant == 2, field(packet, 2));
        assertFalse(((String) field(packet, 4)).isEmpty());
        assertEquals(variant == 1 ? 1 : 0, ((List<?>) field(packet, 3)).size());
        assertTrue(packet.getUnknownFields().asMap().isEmpty());
    }

    Mail mail(int state, int seconds) {
        return new Mail(
                new Mail.MailContent("test", "mail"),
                List.of(),
                Instant.now().getEpochSecond() + seconds,
                0,
                state);
    }

    SocialProtocolV85Test environment;
    SocialProtocolV85Test.MemoryPlayer player;
    TeamManager team;

    @BeforeEach
    void setup() throws Exception {
        environment = new SocialProtocolV85Test();
        environment.setup();
        player = environment.alice;
        set(player, Player.class, "session", player.session);
        team = new TeamManager(player);
        set(player, Player.class, "teamManager", team);
        set(player, Player.class, "staminaManager", allocate(StaminaManager.class));
        set(player, Player.class, "satiationManager", new SatiationManager(player));
        set(player, Player.class, "unlockedScenePoints", new HashMap<>());
        player.setSceneId(3);
    }

    @AfterEach
    void restore() throws Exception {
        environment.restore();
    }

    EntityAvatar deadAvatar(long guid, float maxHp) throws Exception {
        var avatar = allocate(MemoryAvatar.class);
        set(avatar, Avatar.class, "guid", guid);
        set(avatar, Avatar.class, "fightProperties", new Int2FloatOpenHashMap());
        var entity = allocate(EntityAvatar.class);
        set(entity, EntityAvatar.class, "avatar", avatar);
        set(entity, GameEntity.class, "id", 0x01000001 + team.getActiveTeam().size());
        entity.setFightProperty(FightProperty.FIGHT_PROP_MAX_HP, maxHp);
        entity.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 0);
        set(entity, GameEntity.class, "isDead", true);
        set(entity, EntityAvatar.class, "killedType", PlayerDieType.PLAYER_DIE_TYPE_DRAWN);
        set(entity, EntityAvatar.class, "killedBy", 42);
        team.getActiveTeam().add(entity);
        return entity;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void nativeReviveButtonsRestoreHpLifeAndScene(boolean dungeon) throws Exception {
        var first = deadAvatar(0x123456789L, 10000);
        var second = deadAvatar(0x123456790L, 5000);
        environment.router.handle(
                player.session,
                dungeon ? 24287 : 24481,
                new byte[0],
                message(
                                SCHEMA,
                                dungeon ? "IFDMNIEJMBB" : "NNHPHOLDHJC",
                                dungeon ? new int[] {9, 3} : new int[0])
                        .build()
                        .toByteArray());
        assertRevived(first, 4000);
        assertRevived(second, 2000);
        assertEquals(
                2,
                player.packets.stream()
                        .filter(PacketAvatarLifeStateChangeNotify.class::isInstance)
                        .count());
        for (var packet : player.packets) {
            if (packet instanceof PacketAvatarLifeStateChangeNotify) {
                assertEquals(1, AvatarLifeStateChangeNotify.parseFrom(packet.getData()).getLifeState());
                assertNotNull(Protocol48.outbound(packet));
            }
            if (packet instanceof PacketAvatarFightPropUpdateNotify) {
                assertTrue(
                        AvatarFightPropUpdateNotify.parseFrom(packet.getData())
                                        .getFightPropMapOrThrow(FightProperty.FIGHT_PROP_CUR_HP.getId())
                                > 0);
                assertNotNull(Protocol48.outbound(packet));
            }
        }
        assertEquals(
                1, player.packets.stream().filter(PacketPlayerEnterSceneNotify.class::isInstance).count());
        if (dungeon) {
            var rsp = environment.reply(player, PacketDungeonDieOptionRsp.class, 7321, "IMLJAGHHEAA");
            assertEquals(
                    3, ((com.google.protobuf.Descriptors.EnumValueDescriptor) field(rsp, 9)).getNumber());
            assertEquals(0, field(rsp, 2));
        }
    }

    void assertRevived(EntityAvatar entity, float hp) {
        assertTrue(entity.isAlive());
        assertEquals(hp, entity.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        assertNull(entity.getKilledType());
        assertEquals(0, entity.getKilledBy());
        assertEquals(1, ((MemoryAvatar) entity.getAvatar()).saves);
    }

    @Test
    void foodRevivalClearsDeadFlagAndCannotReviveTwice() throws Exception {
        var entity = deadAvatar(0x123456789L, 10000);
        assertTrue(team.reviveAvatar(entity.getAvatar()));
        assertRevived(entity, 1);
        assertFalse(team.reviveAvatar(entity.getAvatar()));
    }

    @Test
    void deathAnimationUsesAvatarGuidInsteadOfSceneEntityId() throws Exception {
        var entity = deadAvatar(0x123456789L, 10000);
        team.onAvatarDie(entity.getId());
        assertTrue(player.packets.isEmpty());
        team.onAvatarDie(entity.getAvatar().getGuid());
        var rsp =
                player.packets.stream()
                        .filter(PacketAvatarDieAnimationEndRsp.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                entity.getAvatar().getGuid(),
                AvatarDieAnimationEndRsp.parseFrom(rsp.getData()).getDieGuid());
        assertEquals(
                1, player.packets.stream().filter(PacketWorldPlayerDieNotify.class::isInstance).count());
    }
}
