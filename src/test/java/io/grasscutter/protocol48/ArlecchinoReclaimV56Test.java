package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;

import com.google.gson.JsonParser;
import emu.grasscutter.data.binout.AbilityData;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.ability.*;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AbilityInvokeEntryHeadOuterClass.AbilityInvokeEntryHead;
import emu.grasscutter.net.proto.AbilityInvokeArgumentOuterClass.AbilityInvokeArgument;
import emu.grasscutter.net.proto.AbilityMetaModifierChangeOuterClass.AbilityMetaModifierChange;
import emu.grasscutter.net.proto.ModifierActionOuterClass.ModifierAction;
import emu.grasscutter.utils.JsonUtils;
import it.unimi.dsi.fastutil.ints.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;

class ArlecchinoReclaimV56Test {
    public static class TestAvatar extends Avatar {
        @Override public int getCoreProudSkillLevel() { return 0; }
        @Override public int getPromoteLevel() { return 2; }
    }
    public static class TestWorld extends World {
        TestPlayer host; List<BasePacket> packets;
        TestWorld() {super(null);}
        @Override public Player getHost() {return host;}
        @Override public void broadcastPacket(BasePacket packet) {packets.add(packet);}
    }
    public static class TestScene extends Scene {
        TestWorld world; Map<Integer,GameEntity> entities;
        TestScene() {super(null,null);}
        @Override public World getWorld(){return world;}
        @Override public GameEntity getEntityById(int id){return entities.get(id);}
        @Override public void broadcastPacket(BasePacket packet){world.packets.add(packet);}
    }
    public static class TestPlayer extends Player {
        TestScene scene; AbilityManager manager;
        @Override public Scene getScene(){return scene;}
        @Override public World getWorld(){return scene.world;}
        @Override public AbilityManager getAbilityManager(){return manager;}
        @Override public TeamManager getTeamManager(){return null;}
        @Override public void sendPacket(BasePacket packet){scene.world.packets.add(packet);}
    }
    TestPlayer player; EntityAvatar avatar; EntityClientGadget gadget; AbilityData data;
    @BeforeEach void setup() throws Exception {
        player=allocate(TestPlayer.class); player.scene=allocate(TestScene.class);
        player.scene.world=allocate(TestWorld.class); player.scene.world.host=player;
        player.scene.world.packets=new ArrayList<>(); player.scene.entities=new HashMap<>();
        player.manager=new AbilityManager(player);
        var model=allocate(TestAvatar.class); set(model,Avatar.class,"avatarId",10000096);
        set(model,Avatar.class,"owner",player); set(model,Avatar.class,"fightProperties",new Int2FloatOpenHashMap());
        avatar=allocate(EntityAvatar.class); set(avatar,EntityAvatar.class,"avatar",model);
        entity(avatar,0x01000001);
        avatar.setFightProperty(FightProperty.FIGHT_PROP_MAX_HP,10000);
        gadget=allocate(EntityClientGadget.class); entity(gadget,0x04000001);
        set(gadget,EntityClientGadget.class,"owner",player);
        set(gadget,EntityClientGadget.class,"ownerEntityId",avatar.getId());
        var rows=JsonParser.parseString(Files.readString(Path.of("resources/BinOutput/Ability/Temp/AvatarAbilities/ConfigAbility_Avatar_Arlecchino.json"))).getAsJsonArray();
        data=JsonUtils.decode(rows.get(0).getAsJsonObject().get("Default"),AbilityData.class);
        gadget.getInstancedAbilities().add(new Ability(data,gadget,player));
    }
    void entity(GameEntity entity,int id) throws Exception {
        set(entity,GameEntity.class,"id",id);set(entity,GameEntity.class,"scene",player.scene);
        set(entity,GameEntity.class,"instancedAbilities",new ArrayList<Ability>());
        set(entity,GameEntity.class,"instancedModifiers",new Int2ObjectOpenHashMap<AbilityModifierController>());
        set(entity,GameEntity.class,"globalAbilityValues",new HashMap<String,Float>());
        player.scene.entities.put(id,entity);
    }
    void change(String name,int instance,ModifierAction action) throws Exception {
        int index=new ArrayList<>(new TreeSet<>(data.modifiers.keySet())).indexOf(name);assertTrue(index>=0);
        var change=AbilityMetaModifierChange.newBuilder().setAction(action).setModifierLocalId(index)
                .setApplyEntityId(avatar.getId()).build();
        player.manager.onAbilityInvoke(AbilityInvokeEntry.newBuilder().setEntityId(gadget.getId())
                .setHead(AbilityInvokeEntryHead.newBuilder().setInstancedAbilityId(1).setInstancedModifierId(instance))
                .setArgumentType(AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_MODIFIER_CHANGE)
                .setAbilityData(change.toByteString()).build());
    }
    float debt(){return avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);}
    @Test void immatureAndMatureMarksGrantTheirResourceDefinedRatios() throws Exception {
        change("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_1",1,ModifierAction.MODIFIER_ACTION_ADDED);
        assertEquals(6500,debt(),0.01);
        change("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_2",2,ModifierAction.MODIFIER_ACTION_ADDED);
        assertEquals(19500,debt(),0.01);
        assertEquals(debt(),avatar.getGlobalAbilityValues().get("Cur_HPDebts"));
    }
    @Test void duplicateModifierAddsDoNotGrantTheSameBondTwice() throws Exception {
        String name="UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_1";
        change(name,1,ModifierAction.MODIFIER_ACTION_ADDED);change(name,1,ModifierAction.MODIFIER_ACTION_ADDED);
        assertEquals(6500,debt(),0.01);
        change(name,1,ModifierAction.MODIFIER_ACTION_REMOVED);change(name,2,ModifierAction.MODIFIER_ACTION_ADDED);
        assertEquals(13000,debt(),0.01);
    }
    @Test void debtIsCappedAndUnrelatedModifiersDoNotGrantIt() throws Exception {
        avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS,18000);
        change("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_2",1,ModifierAction.MODIFIER_ACTION_ADDED);
        assertEquals(20000,debt(),0.01);
    }
    @Test void foreignCasterCannotReceiveOrGrantTheBond() throws Exception {
        set(gadget,EntityClientGadget.class,"owner",allocate(TestPlayer.class));
        change("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_1",1,ModifierAction.MODIFIER_ACTION_ADDED);
        assertEquals(0,debt());
    }
    @Test void largeModifierInstanceIdsAreNotDiscarded() throws Exception {
        change("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_1",30001,ModifierAction.MODIFIER_ACTION_ADDED);
        assertEquals(6500,debt(),0.01);
    }
    @Test void nativeHashedParentAndOriginatingLocalIdStillCreateModifier() throws Exception {
        var previous=GameData.getAbilityDataMap().put(data.abilityName,data);
        int hash=emu.grasscutter.utils.Utils.abilityHash(data.abilityName);
        var previousHash=GameData.getAbilityHashes().put(hash,data.abilityName);
        try {
            int index=new ArrayList<>(new TreeSet<>(data.modifiers.keySet()))
                    .indexOf("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_1");
            var body=AbilityMetaModifierChange.newBuilder().setAction(ModifierAction.MODIFIER_ACTION_ADDED)
                    .setModifierLocalId(index).setApplyEntityId(avatar.getId())
                    .setParentAbilityName(emu.grasscutter.net.proto.AbilityStringOuterClass.AbilityString.newBuilder().setHash(hash)).build();
            byte[] nativeBody=emu.grasscutter.net.proto48.Protocol48.outbound("AbilityMetaModifierChange",body.toByteArray());
            var wire=AbilityInvokeEntry.newBuilder().setEntityId(gadget.getId())
                    .setHead(AbilityInvokeEntryHead.newBuilder().setInstancedModifierId(30002).setLocalId(65537))
                    .setArgumentType(AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_MODIFIER_CHANGE)
                    .setAbilityData(com.google.protobuf.ByteString.copyFrom(nativeBody)).build();
            emu.grasscutter.net.proto48.AbilityMessages48.process(player,wire);
            assertEquals(6500,debt(),0.01);
        } finally {
            if(previous==null)GameData.getAbilityDataMap().remove(data.abilityName);else GameData.getAbilityDataMap().put(data.abilityName,previous);
            if(previousHash==null)GameData.getAbilityHashes().remove(hash);else GameData.getAbilityHashes().put(hash,previousHash);
        }
    }
    @Test void clearHandlerReclaimsOnlyObservedNearbyMarksOnce() throws Exception {
        var previous=GameData.getAbilityDataMap().put(data.abilityName,data);
        try {
            var now=new long[]{1000};
            var helper=new ArlecchinoReclaim48(player,()->now[0]);
            set(player,Player.class,"position",new emu.grasscutter.game.world.Position());
            var monster=allocate(EntityMonster.class);entity(monster,0x02000001);
            set(monster,EntityMonster.class,"position",new emu.grasscutter.game.world.Position(2,0,2));
            helper.skillStarted(avatar,10962);
            var markData=new AbilityData();markData.abilityName="Avatar_Arlecchino_HPDebtsMark";
            helper.onModifierAdded(monster,null,markData,"UNIQUE_Avatar_Arlecchino_HPDebtsMark_Handler_OnMonster",
                    new emu.grasscutter.data.binout.AbilityModifier(),avatar.getId());
            now[0]+=5100;
            var clear=data.modifiers.get("Arlecchino_Clear_HPDebtsMark_Handler");
            helper.onModifierAdded(avatar,null,data,"Arlecchino_Clear_HPDebtsMark_Handler",clear,avatar.getId());
            assertEquals(13000,debt(),0.01);
            helper.onModifierAdded(avatar,null,data,"Arlecchino_Clear_HPDebtsMark_Handler",clear,avatar.getId());
            helper.onModifierAdded(monster,null,data,"UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_2",
                    data.modifiers.get("UNIQUE_Avatar_Arlecchino_ExtraAttack_AddHpDebts_2"),avatar.getId());
            assertEquals(13000,debt(),0.01);
        } finally {
            if(previous==null)GameData.getAbilityDataMap().remove(data.abilityName);else GameData.getAbilityDataMap().put(data.abilityName,previous);
        }
    }
    @Test void actualSkillHitThenChargedHitCanReclaimWithoutAChildModifierPacket() throws Exception {
        var previous=GameData.getAbilityDataMap().put(data.abilityName,data);
        try {
            var now=new long[]{1000};
            var helper=new ArlecchinoReclaim48(player,()->now[0]);
            set(player,Player.class,"position",new emu.grasscutter.game.world.Position());
            var monster=allocate(EntityMonster.class);entity(monster,0x02000002);
            set(monster,EntityMonster.class,"position",new emu.grasscutter.game.world.Position(3,0,3));
            helper.skillStarted(avatar,10962);
            var hit=emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult.newBuilder()
                    .setAttackerId(avatar.getId()).setDefenseId(monster.getId());
            helper.combatHit(hit.setAnimEventId("ElementalArt_EndAttack").build());
            helper.combatHit(hit.setAnimEventId("ATK01").build());
            assertEquals(0,debt());
            now[0]+=5100;
            helper.combatHit(hit.setAnimEventId("ExtraAttack").build());
            assertEquals(13000,debt(),0.01);
            helper.combatHit(hit.build());
            assertEquals(13000,debt(),0.01);
        } finally {
            if(previous==null)GameData.getAbilityDataMap().remove(data.abilityName);else GameData.getAbilityDataMap().put(data.abilityName,previous);
        }
    }
}
