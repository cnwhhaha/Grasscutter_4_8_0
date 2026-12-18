package emu.grasscutter.game.player;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.EntityWidget;
import emu.grasscutter.game.props.SceneType;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.WidgetDoBagReqOuterClass.WidgetDoBagReq;
import emu.grasscutter.net.proto.WidgetGadgetDataOuterClass.WidgetGadgetData;
import emu.grasscutter.server.packet.send.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.LongSupplier;

/** Owns ephemeral placed widgets. The persistent portable anchor keeps its separate lifecycle. */
public final class WidgetGadgets48 {
    public record Definition(
            int materialId, int gadgetId, int lifetime, boolean consume, int maxCount, String jsonName) {}

    private record Placed(EntityWidget entity, long expires) {}

    private static final Map<Integer, Definition> DEFINITIONS = load();
    private final Player player;
    private final LongSupplier clock;
    private final Map<Integer, Placed> placed = new LinkedHashMap<>();

    public WidgetGadgets48(Player player) {
        this(player, System::currentTimeMillis);
    }

    public WidgetGadgets48(Player player, LongSupplier clock) {
        this.player = player;
        this.clock = clock;
    }

    public static Collection<Definition> definitions() {
        return DEFINITIONS.values();
    }

    public static boolean supports(int material) {
        return DEFINITIONS.containsKey(material);
    }

    private static Map<Integer, Definition> load() {
        try (var input = WidgetGadgets48.class.getResourceAsStream("/proto48/widget-placements.json")) {
            if (input == null) throw new IllegalStateException("Missing 4.8 widget placements");
            var result = new LinkedHashMap<Integer, Definition>();
            for (var row :
                    com.google.gson.JsonParser.parseReader(
                                    new InputStreamReader(input, StandardCharsets.UTF_8))
                            .getAsJsonArray()) {
                var o = row.getAsJsonObject();
                var value =
                        new Definition(
                                o.get("materialId").getAsInt(),
                                o.get("gadgetId").getAsInt(),
                                o.get("lifetime").getAsInt(),
                                o.get("consume").getAsBoolean(),
                                o.get("maxCount").getAsInt(),
                                o.get("jsonName").getAsString());
                result.put(value.materialId(), value);
            }
            return Collections.unmodifiableMap(result);
        } catch (java.io.IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public Retcode use(WidgetDoBagReq req) {
        synchronized (player) {
            var def = DEFINITIONS.get(req.getMaterialId());
            if (def == null) return Retcode.RET_INVALID_WIDGET_MATERIAL_ID;
            tick();
            int operation = req.hasWidgetCreatorInfo() ? req.getWidgetCreatorInfo().getOpTypeValue() : 0;
            if (operation < 0 || operation > 2) return Retcode.RET_INVALID_WIDGET_MATERIAL_ID;
            int requestedEntity =
                    req.hasWidgetCreatorInfo() ? req.getWidgetCreatorInfo().getEntityId() : 0;
            if (operation == 1) {
                if (requestedEntity != 0) {
                    var existing = placed.get(requestedEntity);
                    if (existing == null || existing.entity().getMaterialId() != def.materialId())
                        return Retcode.RET_INVALID_WIDGET_MATERIAL_ID;
                    remove(existing);
                } else {
                    for (var existing : matching(def.materialId())) remove(existing);
                }
                return Retcode.RET_SUCC;
            }
            var item = player.getInventory().getFirstItem(def.materialId());
            if (item == null || item.getCount() < 1) return Retcode.RET_ITEM_NOT_EXIST;
            var scene = player.getScene();
            if (PortableAnchor.isInHome(player)) return Retcode.RET_CANT_USE_WIDGET_IN_HOME_SCENE;
            if (scene == null || scene.getSceneType() != SceneType.SCENE_WORLD)
                return Retcode.RET_NOT_IN_WORLD_SCENE;
            var location =
                    req.hasWidgetCreatorInfo() && req.getWidgetCreatorInfo().getLocationInfo().hasPos()
                            ? req.getWidgetCreatorInfo().getLocationInfo()
                            : req.getLocationInfo();
            // v70 used the client's placement hit verbatim. Never substitute the avatar's feet
            // or guess a point in front of it when that hit is absent.
            if (!location.hasPos()) return Retcode.RET_INVALID_WIDGET_MATERIAL_ID;
            var pos = new Position(location.getPos());
            var rot = location.hasRot() ? new Position(location.getRot()) : player.getRotation().clone();
            if (!finite(pos) || !finite(rot) || distanceSquared(pos, player.getPosition()) > 100)
                return Retcode.RET_INVALID_WIDGET_MATERIAL_ID;
            var gadget = GameData.getGadgetDataMap().get(def.gadgetId());
            if (gadget == null || gadget.getJsonName() == null)
                return Retcode.RET_INVALID_WIDGET_MATERIAL_ID;
            // Construct before consuming; missing or malformed resource data must not spend an item.
            var entity = new EntityWidget(scene, player, def.materialId(), def.gadgetId(), pos, rot);
            if (def.consume() && !player.getInventory().removeItem(item, 1))
                return Retcode.RET_ITEM_NOT_EXIST;
            var old = matching(def.materialId());
            if (operation == 2) {
                for (var previous : old) remove(previous);
            } else if (old.size() >= def.maxCount()) {
                remove(old.get(0));
            }
            placed.put(
                    entity.getId(),
                    new Placed(
                            entity,
                            def.lifetime() == 0 ? Long.MAX_VALUE : clock.getAsLong() + def.lifetime() * 1000L));
            scene.addEntity(entity);
            notifyData(def.gadgetId());
            return Retcode.RET_SUCC;
        }
    }

    public EntityWidget find(int material) {
        synchronized (player) {
            return matching(material).stream().map(Placed::entity).findFirst().orElse(null);
        }
    }

    public boolean destroyedByOwner(int entityId) {
        synchronized (player) {
            var existing = placed.get(entityId);
            if (existing == null) return false;
            remove(existing);
            return true;
        }
    }

    private List<Placed> matching(int material) {
        return placed.values().stream().filter(p -> p.entity().getMaterialId() == material).toList();
    }

    private void remove(Placed value) {
        placed.remove(value.entity().getId());
        var scene = value.entity().getScene();
        if (scene.getEntityById(value.entity().getId()) == value.entity())
            scene.removeEntity(
                    value.entity(),
                    emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType.VISION_TYPE_REMOVE);
        notifyData(value.entity().getGadgetId());
    }

    public void clear(Scene scene) {
        synchronized (player) {
            for (var value : List.copyOf(placed.values()))
                if (value.entity().getScene() == scene) remove(value);
        }
    }

    public void tick() {
        synchronized (player) {
            for (var value : List.copyOf(placed.values())) {
                if (value.expires() <= clock.getAsLong()
                        || value.entity().getScene() != player.getScene()
                        || value.entity().getScene().getEntityById(value.entity().getId()) != value.entity())
                    remove(value);
            }
        }
    }

    public List<WidgetGadgetData> data() {
        synchronized (player) {
            var groups = new TreeMap<Integer, List<Integer>>();
            for (var value : placed.values())
                groups
                        .computeIfAbsent(value.entity().getGadgetId(), k -> new ArrayList<>())
                        .add(value.entity().getId());
            return groups.entrySet().stream()
                    .map(
                            e ->
                                    WidgetGadgetData.newBuilder()
                                            .setGadgetId(e.getKey())
                                            .addAllGadgetEntityIdList(e.getValue())
                                            .build())
                    .toList();
        }
    }

    private void notifyData(int gadgetId) {
        player.sendPacket(
                new PacketWidgetGadgetDataNotify(
                        gadgetId,
                        placed.values().stream()
                                .filter(p -> p.entity().getGadgetId() == gadgetId)
                                .map(p -> p.entity().getId())
                                .toList()));
        if (gadgetId == 70500055) player.sendPacket(new PacketWispCageDataNotify(player));
    }

    public void sync() {
        tick();
        player.sendPacket(new PacketWidgetGadgetAllDataNotify(data()));
        player.sendPacket(new PacketWispCageDataNotify(player));
    }

    private static boolean finite(Position p) {
        return Float.isFinite(p.getX()) && Float.isFinite(p.getY()) && Float.isFinite(p.getZ());
    }

    private static float distanceSquared(Position a, Position b) {
        float x = a.getX() - b.getX(), y = a.getY() - b.getY(), z = a.getZ() - b.getZ();
        return x * x + y * y + z * z;
    }
}
