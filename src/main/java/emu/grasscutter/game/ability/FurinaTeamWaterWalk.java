package emu.grasscutter.game.ability;

import com.google.protobuf.ByteString;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.entity.EntityClientGadget;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.Scene;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AbilityInvokeEntryHeadOuterClass.AbilityInvokeEntryHead;
import emu.grasscutter.net.proto.AbilityAppliedAbilityOuterClass.AbilityAppliedAbility;
import emu.grasscutter.net.proto.AbilityInvokeArgumentOuterClass.AbilityInvokeArgument;
import emu.grasscutter.net.proto.AbilityMetaAddAbilityOuterClass.AbilityMetaAddAbility;
import emu.grasscutter.net.proto.AbilityMetaModifierChangeOuterClass.AbilityMetaModifierChange;
import emu.grasscutter.net.proto.AbilityStringOuterClass.AbilityString;
import emu.grasscutter.net.proto.ForwardTypeOuterClass.ForwardType;
import emu.grasscutter.net.proto.ModifierActionOuterClass.ModifierAction;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketAbilityInvocationsNotify;
import emu.grasscutter.utils.Utils;
import java.io.IOException;
import java.util.*;
import java.util.function.LongSupplier;

/** Executes the existing water action; all state shares the player's tick monitor.
 * Never take a second helper monitor before calling synchronized Player methods:
 * that inverts Player.onTick's lock order and blocks the global game event loop.
 */
public class FurinaTeamWaterWalk {
    public static final int FURINA = 10000089;
    public static final int CONTROLLER = 41089010;
    public static final String ABILITY = "Avatar_Furina_ElementalArt";
    public static final String ON = "Furina_MoveOnWater_On";
    public static final String OFF = "Furina_MoveOnWater_Off";
    public static final String MARK = "_ABILITY_Furina_MoveOnWater_Mark";
    private record Applied(EntityAvatar avatar) {}
    private final Player player;
    private final LongSupplier clock;
    private final Map<Integer, Applied> applied = new LinkedHashMap<>();
    private final Map<Integer, EntityAvatar> pendingOff = new LinkedHashMap<>();
    private final Map<Integer, Integer> abilityIdHighWater = new HashMap<>();
    private final Map<Integer, Set<Integer>> temporaryAbilityIds = new HashMap<>();
    private Scene scene;
    private Scene observedScene;
    private EntityAvatar caster;
    private int controllerId, lastCurrentAvatarId;
    private long expires;

    public FurinaTeamWaterWalk(Player player) { this(player, System::currentTimeMillis); }
    public FurinaTeamWaterWalk(Player player, LongSupplier clock) {
        this.player = Objects.requireNonNull(player); this.clock = Objects.requireNonNull(clock);
    }

    /** Skill-success is also available when the client keeps its controller gadget local. */
    public void skillSucceeded(EntityAvatar owner, int skillId) {
        synchronized (player) {
            if (skillId != 10892 || owner.getAvatar().getAvatarId() != FURINA
                    || !player.getTeamManager().getActiveTeam().contains(owner)) return;
            start(owner, 0);
        }
    }

    public void nativeWaterFlag(EntityAvatar owner, float value) {
        synchronized (player) {
            if (!Float.isFinite(value) || owner.getAvatar().getAvatarId() != FURINA
                    || !player.getTeamManager().getActiveTeam().contains(owner)) return;
            if (value <= 0.5f) { if (caster == owner) clear(); }
            else if (scene == null) start(owner, 0); // Repeated think events must not extend the duration.
        }
    }

    public void controllerCreated(EntityClientGadget gadget) {
        synchronized (player) {
            if (gadget.getGadgetId() != CONTROLLER || gadget.getOwner() != player) return;
            var owner = player.getTeamManager().getActiveTeam().stream()
                    .filter(a -> a.getId() == gadget.getOwnerEntityId() && a.getAvatar().getAvatarId() == FURINA)
                    .findFirst().orElse(null);
            if (owner == null || owner.getScene() != player.getScene()) return;
            start(owner, gadget.getId());
        }
    }

    private void start(EntityAvatar owner, int controller) {
        if (player.getScene() == null || owner.getScene() != player.getScene()) return;
        int id = findAbilityId(owner);
        if (id == 0 || modifierIndex(ON) < 0 || modifierIndex(OFF) < 0) {
            Grasscutter.getLogger().warn("[FurinaWater] Missing original Furina ability or movement modifiers");
            return;
        }
        if (scene != null && (scene != player.getScene() || caster != owner)) clear();
        int knownController = scene == player.getScene() && caster == owner ? controllerId : 0;
        if (knownController != 0 && scene.getEntityById(knownController) == null) knownController = 0;
        scene = player.getScene(); caster = owner;
        controllerId = controller != 0 ? controller : knownController;
        expires = clock.getAsLong() + 30000;
        synchronizeTeam();
        Grasscutter.getLogger().info("[FurinaWater] UID {} sent recipient-owned water-walk commands to {} teammates",
                player.getUid(), applied.size());
    }

    public void controllerDestroyed(int id) {
        synchronized (player) {
            if (controllerId == id) clear();
        }
    }

    public void tick() {
        synchronized (player) {
            refreshIdTracking();
            var current = player.getTeamManager().getCurrentAvatarEntity();
            if (current != null && pendingOff.remove(current.getId()) != null
                    && !applied.containsKey(current.getId()) && current != caster) pulse(current, OFF);
            if (scene == null) return;
            if (clock.getAsLong() >= expires || player.getScene() != scene
                    || controllerId != 0 && scene.getEntityById(controllerId) == null
                    || !player.getTeamManager().getActiveTeam().contains(caster)) {
                clear(); return;
            }
            synchronizeTeam();
            current = player.getTeamManager().getCurrentAvatarEntity();
            int currentId = current == null ? 0 : current.getId();
            if (currentId != lastCurrentAvatarId && applied.containsKey(currentId))
                pulse(current, ON); // An inactive avatar may fail the native movement readiness gates.
            lastCurrentAvatarId = currentId;
        }
    }

    private void synchronizeTeam() {
        var team = player.getTeamManager().getActiveTeam();
        for (var entry : List.copyOf(applied.entrySet())) {
            if (!team.contains(entry.getValue().avatar)) {
                disable(entry.getValue()); applied.remove(entry.getKey());
            }
        }
        for (var avatar : team) {
            if (avatar == caster || avatar.getScene() != scene || applied.containsKey(avatar.getId())) continue;
            if (pulse(avatar, ON)) {
                pendingOff.remove(avatar.getId());
                applied.put(avatar.getId(), new Applied(avatar));
            }
        }
        var current = player.getTeamManager().getCurrentAvatarEntity();
        if (lastCurrentAvatarId == 0 && current != null) lastCurrentAvatarId = current.getId();
    }

    /** Track actual client IDs, including dynamically added/removed abilities absent from embryos. */
    public boolean observeInvocation(AbilityInvokeEntry invoke) throws IOException {
        synchronized (player) {
            // Generic ability handling can run before a player's team has been initialized.
            if (player.getTeamManager() == null || player.getTeamManager().getActiveTeam() == null) return false;
            var owned = refreshIdTracking();
            var head = invoke.getHead();
            int source = head.getTargetId() == 0 ? invoke.getEntityId() : head.getTargetId();
            int id = head.getInstancedAbilityId();
            if (owned.contains(source) && id > 0) abilityIdHighWater.merge(source, id, Math::max);
            if (owned.contains(invoke.getEntityId()) && invoke.getArgumentType()
                    == AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_ADD_NEW_ABILITY) {
                int added = AbilityMetaAddAbility.parseFrom(invoke.getAbilityData()).getAbility().getInstancedAbilityId();
                if (added > 0) abilityIdHighWater.merge(invoke.getEntityId(), added, Math::max);
            }
            // These short-lived native instances are deliberately not server combat abilities.
            return owned.contains(source) && temporaryAbilityIds.getOrDefault(source, Set.of()).contains(id);
        }
    }

    private int allocateAbilityId(EntityAvatar avatar) {
        refreshIdTracking();
        int highest = abilityIdHighWater.getOrDefault(avatar.getId(), 0);
        for (var embryo : avatar.getAbilityControlBlock().getAbilityEmbryoListList())
            highest = Math.max(highest, embryo.getAbilityId());
        if (avatar.getInstancedAbilities() != null)
            highest = Math.max(highest, avatar.getInstancedAbilities().size());
        if (highest == Integer.MAX_VALUE) throw new IllegalStateException("Ability instance IDs exhausted");
        int id = highest + 1;
        abilityIdHighWater.put(avatar.getId(), id);
        temporaryAbilityIds.computeIfAbsent(avatar.getId(), ignored -> new HashSet<>()).add(id);
        return id;
    }

    private Set<Integer> refreshIdTracking() {
        if (observedScene != player.getScene()) {
            abilityIdHighWater.clear(); temporaryAbilityIds.clear(); pendingOff.clear();
            observedScene = player.getScene();
        }
        var owned = new HashSet<Integer>();
        for (var avatar : player.getTeamManager().getActiveTeam()) owned.add(avatar.getId());
        pendingOff.entrySet().removeIf(e -> !owned.contains(e.getKey())
                || e.getValue().getScene() != observedScene);
        // Keep departing avatars only until synchronizeTeam sends their final Off.
        var retained = new HashSet<>(owned);
        for (var value : applied.values()) if (value.avatar.getScene() == observedScene)
            retained.add(value.avatar.getId());
        abilityIdHighWater.keySet().retainAll(retained);
        temporaryAbilityIds.keySet().retainAll(retained);
        return owned;
    }

    private void disable(Applied value) {
        if (player.getScene() != scene || value.avatar.getScene() != scene) return;
        pulse(value.avatar, OFF);
        // The native authority/readiness gates can skip an inactive avatar's Off too.
        if (player.getTeamManager().getCurrentAvatarEntity() != value.avatar)
            pendingOff.put(value.avatar.getId(), value.avatar);
    }

    private void clear() {
        applied.values().forEach(this::disable); applied.clear();
        scene = null; caster = null; controllerId = 0; lastCurrentAvatarId = 0; expires = 0;
    }

    protected boolean pulse(EntityAvatar avatar, String modifier) {
        try {
            int existing = findAbilityId(avatar);
            boolean temporary = existing == 0;
            int abilityId = temporary ? allocateAbilityId(avatar) : existing;
            var parent = AbilityString.newBuilder().setStr(ABILITY);
            var head = AbilityInvokeEntryHead.newBuilder().setTargetId(avatar.getId())
                    .setModifierConfigLocalId(modifierIndex(modifier))
                    .setInstancedAbilityId(abilityId).build();
            var entries = new ArrayList<AbilityInvokeEntry>();
            if (temporary) {
                var add = AbilityMetaAddAbility.newBuilder().setAbility(AbilityAppliedAbility.newBuilder()
                        .setAbilityName(parent).setAbilityOverride(AbilityString.newBuilder().setStr("Default"))
                        .setInstancedAbilityId(abilityId)).build();
                entries.add(entry(avatar, head, AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_ADD_NEW_ABILITY,
                        "AbilityMetaAddAbility", add.toByteArray()));
            }
            // Command (2) executes onAdded synchronously on the authority. State sync (1) does not.
            for (var action : List.of(ModifierAction.MODIFIER_ACTION_ADDED, ModifierAction.MODIFIER_ACTION_REMOVED)) {
                var change = AbilityMetaModifierChange.newBuilder().setAction(action)
                        .setModifierLocalId(modifierIndex(modifier)).setParentAbilityName(parent)
                        .setParentAbilityOverride(AbilityString.newBuilder().setStr("Default"))
                        .setApplyEntityId(avatar.getId()).build();
                entries.add(entry(avatar, head,
                        AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_COMMAND_MODIFIER_CHANGE_REQUEST,
                        "AbilityMetaModifierChange", change.toByteArray()));
            }
            // On/Off have no onRemoved actions. The movement flag remains until the explicit Off pulse.
            // Remove before the native ability initialization queue runs: no skill handlers or mixins.
            if (temporary) entries.add(entry(avatar, head,
                    AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_REMOVE_ABILITY, null, null));
            player.sendPacket(new PacketAbilityInvocationsNotify(entries));
            return true;
        } catch (IOException exception) {
            Grasscutter.getLogger().error("[FurinaWater] Could not encode movement modifier", exception);
            return false;
        }
    }

    private static AbilityInvokeEntry entry(EntityAvatar avatar, AbilityInvokeEntryHead head,
            AbilityInvokeArgument type, String message, byte[] data) throws IOException {
        var entry = AbilityInvokeEntry.newBuilder().setEntityId(avatar.getId()).setHead(head)
                .setArgumentType(type).setForwardType(ForwardType.FORWARD_TYPE_TO_ALL);
        if (message != null) entry.setAbilityData(ByteString.copyFrom(Protocol48.outbound(message, data)));
        return entry.build();
    }

    static int findAbilityId(EntityAvatar avatar) {
        int hash = Utils.abilityHash(ABILITY);
        return avatar.getAbilityControlBlock().getAbilityEmbryoListList().stream()
                .filter(a -> a.getAbilityNameHash() == hash).mapToInt(a -> a.getAbilityId())
                .findFirst().orElse(0);
    }

    /** Native modifier/action local IDs use the same ordinal key order as AbilityData.initialize. */
    public static int modifierIndex(String name) {
        var data = GameData.getAbilityData(ABILITY);
        if (data == null || data.modifiers == null) return -1;
        return new ArrayList<>(new TreeSet<>(data.modifiers.keySet())).indexOf(name);
    }
}
