package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.commands.BondOfLifeCommand;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

class BondOfLifeCommandProtocolTest {
    static final Unsafe MEMORY;
    static final Descriptors.FileDescriptor NATIVE;
    static {
        try(var input=BondOfLifeCommandProtocolTest.class.getResourceAsStream("/protocol48/bond-of-life-4.8.pb")){
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            var field=Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);MEMORY=(Unsafe)field.get(null);
        }catch(Exception error){throw new ExceptionInInitializerError(error);}
    }
    public static class TestWorld extends World {
        List<BasePacket> packets; TestWorld(){super(null);}
        @Override public void broadcastPacket(BasePacket packet){packets.add(packet);}
    }
    public static class TestEntity extends EntityAvatar {
        Int2FloatMap properties;TestWorld world;TestEntity(){super((emu.grasscutter.game.avatar.Avatar)null);}
        @Override public Int2FloatMap getFightProperties(){return properties;}
        @Override public World getWorld(){return world;}
    }
    public static class TestPlayer extends Player {
        TeamManager teams;
        @Override public TeamManager getTeamManager(){return teams;}
    }
    TestWorld world;TestEntity avatar;TestPlayer player;
    static <T>T allocate(Class<T> type)throws Exception{return type.cast(MEMORY.allocateInstance(type));}
    @BeforeEach void setup()throws Exception{
        assertNotNull(Grasscutter.getConfig());world=allocate(TestWorld.class);world.packets=new ArrayList<>();
        avatar=allocate(TestEntity.class);avatar.world=world;avatar.properties=new Int2FloatOpenHashMap();
        avatar.properties.put(FightProperty.FIGHT_PROP_MAX_HP.getId(),10000f);
        avatar.properties.put(FightProperty.FIGHT_PROP_CUR_HP.getId(),8000f);
        player=allocate(TestPlayer.class);player.teams=new TeamManager(player);player.teams.getActiveTeam().add(avatar);
    }
    void command(String...args){new BondOfLifeCommand().execute(null,player,List.of(args));}
    float debt(){return avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS);}
    DynamicMessage nativeMessage(int index,String raw)throws Exception{
        var wire=Protocol48.outbound(world.packets.get(index));assertNotNull(wire);
        var value=DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw),wire.getData());
        assertTrue(value.getUnknownFields().asMap().isEmpty());return value;
    }
    @Test void settingOneHundredPercentSendsTheNativeDebtProperty()throws Exception{
        command("100");assertEquals(10000f,debt());assertEquals(2,world.packets.size());
        var legacy=emu.grasscutter.net.proto.EntityFightPropUpdateNotifyOuterClass.EntityFightPropUpdateNotify
                .parseFrom(world.packets.get(0).getData());
        assertEquals(10000f,legacy.getFightPropMapOrThrow(2004));
        var rules=Protocol48.outbound(world.packets.get(0));assertNotNull(rules);
        var type=NATIVE.getMessageTypes().stream().filter(t->t.getFields().stream().anyMatch(Descriptors.FieldDescriptor::isMapField))
                .findFirst().orElseThrow();
        var nativeValue=DynamicMessage.parseFrom(type,rules.getData());
        var map=type.getFields().stream().filter(Descriptors.FieldDescriptor::isMapField).findFirst().orElseThrow();
        var entry=(Message)((List<?>)nativeValue.getField(map)).get(0);
        assertEquals(2004,entry.getField(entry.getDescriptorForType().findFieldByNumber(1)));
        assertEquals(10000f,entry.getField(entry.getDescriptorForType().findFieldByNumber(2)));
        assertEquals(8000f,avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
    }
    @Test void clearUsesTheNativeDebtPayFinishReason()throws Exception{
        avatar.properties.put(2004,15000f);command("clear");assertEquals(0f,debt());
        var reason=nativeMessage(1,"MGGDDDHINMH");
        assertEquals(2,
                ((Descriptors.EnumValueDescriptor)reason.getField(reason.getDescriptorForType().findFieldByNumber(4))).getNumber());
    }
    @Test void replacingAnExistingBondDoesNotAddItAgain(){avatar.properties.put(2004,10000f);command("50%");assertEquals(5000f,debt());}
    @Test void twoHundredPercentMatchesTheExistingAbilityLimit(){command("200");assertEquals(20000f,debt());}
    @Test void clearingAnAlreadyEmptyBondDoesNotBroadcastANoOp(){command("0");assertEquals(0f,debt());assertTrue(world.packets.isEmpty());}
    @ParameterizedTest @ValueSource(strings={"-1","201","NaN","Infinity","1e39","invalid",""})
    void invalidAmountsLeaveCombatStateUntouched(String amount){command(amount);assertEquals(0f,debt());assertTrue(world.packets.isEmpty());}
    @Test void onlyTheCurrentAvatarReceivesTheBond()throws Exception{
        var other=allocate(TestEntity.class);other.properties=new Int2FloatOpenHashMap();other.world=world;
        player.teams.getActiveTeam().add(other);command("75");
        assertEquals(7500f,debt());assertEquals(0f,other.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP_DEBTS));
    }
    private String query() {
        var logger=(ch.qos.logback.classic.Logger)Grasscutter.getLogger();
        var appender=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        appender.start();logger.addAppender(appender);
        try {command("now");return appender.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));}
        finally {logger.detachAppender(appender);appender.stop();}
    }
    @Test void nowReportsActualDebtAsAPercentageOfMaximumHpWithoutChangingCombatState() {
        avatar.properties.put(2004,3750f);var message=query();
        assertTrue(message.contains("37.50"),message);assertTrue(message.contains("3750.00"),message);
        assertTrue(message.contains("10000.00"),message);assertEquals(3750f,debt());
        assertEquals(8000f,avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));assertTrue(world.packets.isEmpty());
    }
    @Test void nowUsesCurrentMaximumHpAndSupportsZeroDebt() {
        avatar.properties.put(2004,7500f);avatar.properties.put(FightProperty.FIGHT_PROP_MAX_HP.getId(),20000f);
        var message=query();assertTrue(message.contains("37.50"),message);assertTrue(message.contains("7500.00"),message);
        avatar.properties.put(2004,0f);message=query();assertTrue(message.contains("0.00"),message);assertTrue(world.packets.isEmpty());
    }
    @Test void nowRejectsAnInvalidMaximumHpWithoutMutatingDebt() {
        avatar.properties.put(2004,100f);avatar.properties.put(FightProperty.FIGHT_PROP_MAX_HP.getId(),0f);query();assertEquals(100f,debt());assertTrue(world.packets.isEmpty());
    }
}
