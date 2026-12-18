package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.AbilityData;
import emu.grasscutter.game.ability.AbilityManager;
import emu.grasscutter.game.ability.ArlecchinoReclaim48;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.entity.EntityMonster;
import emu.grasscutter.game.player.TeamManager;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult;
import emu.grasscutter.net.proto.EvtDoSkillSuccNotifyOuterClass.EvtDoSkillSuccNotify;
import emu.grasscutter.net.proto48.Protocol48;
import org.junit.jupiter.api.*;

class ArlecchinoReclaimV59Test {
    long now;
    ArlecchinoReclaim48 reclaim;
    EntityMonster monster;
    emu.grasscutter.data.binout.AbilityData previous;
    ArlecchinoReclaimV56Test fixture;
    CurrentPlayer player;
    EntityAvatar avatar;
    AbilityData data;

    public static class CurrentPlayer extends ArlecchinoReclaimV56Test.TestPlayer {
        TeamManager team;

        @Override
        public TeamManager getTeamManager() {
            return team;
        }
    }

    @BeforeEach
    void setup() throws Exception {
        fixture = new ArlecchinoReclaimV56Test();
        fixture.setup();
        avatar = fixture.avatar;
        data = fixture.data;
        var replacement = allocate(CurrentPlayer.class);
        replacement.scene = fixture.player.scene;
        replacement.manager = new AbilityManager(replacement);
        replacement.team = new TeamManager(replacement);
        replacement.team.getActiveTeam().add(avatar);
        replacement.scene.world.host = replacement;
        set(avatar.getAvatar(), Avatar.class, "owner", replacement);
        set(fixture.gadget, emu.grasscutter.game.entity.EntityClientGadget.class, "owner", replacement);
        player = replacement;
        now = 1000;
        reclaim = new ArlecchinoReclaim48(player, () -> now);
        set(player.manager, AbilityManager.class, "arlecchinoReclaim", reclaim);
        set(player, emu.grasscutter.game.player.Player.class, "position", new Position());
        monster = allocate(EntityMonster.class);
        fixture.entity(monster, 0x02000010);
        set(monster, EntityMonster.class, "position", new Position(3, 0, 3));
        previous = GameData.getAbilityDataMap().put(data.abilityName, data);
        reclaim.skillStarted(avatar, 10962);
        reclaim.combatHit(hit("ElementalArt_EndAttack"));
    }

    float debt() {
        return avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);
    }

    @AfterEach
    void restoreAbility() {
        if (previous == null) GameData.getAbilityDataMap().remove(data.abilityName);
        else GameData.getAbilityDataMap().put(data.abilityName, previous);
    }

    AttackResult hit(String animation) {
        return AttackResult.newBuilder()
                .setAttackerId(avatar.getId())
                .setDefenseId(monster.getId())
                .setAnimEventId(animation)
                .build();
    }

    @Test
    void chargedSkillReclaimsWithoutHittingAnEnemy() {
        reclaim.skillStarted(avatar, 10961);
        assertEquals(6500, debt(), 0.01);
        reclaim.skillStarted(avatar, 10961);
        reclaim.combatHit(hit("ExtraAttack"));
        assertEquals(6500, debt(), 0.01);
    }

    @Test
    void followupStrikeDoesNotEraseTheDirectivesFromTheSameSkill() {
        reclaim.skillStarted(avatar, 10963);
        now += 5100;
        reclaim.skillStarted(avatar, 10961);
        assertEquals(13000, debt(), 0.01);
    }

    @Test
    void chargedSkillDoesNotGrantExpiredOrOutOfRangeDirectives() throws Exception {
        set(monster, EntityMonster.class, "position", new Position(100, 0, 0));
        reclaim.skillStarted(avatar, 10961);
        assertEquals(0, debt());
        set(monster, EntityMonster.class, "position", new Position(3, 0, 3));
        now += 30001;
        reclaim.skillStarted(avatar, 10961);
        assertEquals(0, debt());
    }

    @Test
    void normalAttackSkillDoesNotReclaimDirectives() {
        reclaim.skillStarted(avatar, 10966);
        assertEquals(0, debt());
    }

    @Test
    void nativeSkillNotificationKeepsItsCasterAndReachesTheRealAbilityManager() throws Exception {
        var wire =
                message("arlecchino-reclaim-v59-4.8.pb", "FIIMEBKNADC", 11, avatar.getId(), 14, 10961)
                        .build()
                        .toByteArray();
        var notify = EvtDoSkillSuccNotify.parseFrom(Protocol48.inbound("EvtDoSkillSuccNotify", wire));
        assertEquals(avatar.getId(), notify.getCasterId());
        player.manager.onSkillStart(player, notify.getSkillId(), notify.getCasterId());
        assertEquals(6500, debt(), 0.01);
    }
}
