package emu.grasscutter.net.proto48;

import com.google.gson.Gson;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Translates the existing game model's protobufs to the verified 4.8 wire schema. */
public final class Protocol48 {
    private static final Map<String, MessageRule> MESSAGES = load();
    private static final Map<Integer, String> OLD_OPCODES = oldOpcodes();
    private static final Set<String> NATIVE_LOGIN = Set.of("GetPlayerTokenReq", "GetPlayerTokenRsp", "PlayerLoginReq", "PlayerLoginRsp");
    // Private model envelope, never a field in the 4.8 protocol. Preserve native layout
    // features (doors, stairs, furniture groups, planting) that the editable model omits.
    private static final int HOME_LAYOUT_EXTRAS = 60001;
    private static final Set<String> HOME_LAYOUTS = Set.of("HomeSceneArrangementInfo",
            "HomeBlockArrangementInfo", "HomeFurnitureData", "HomeFurnitureGroupData",
            "HomeFurnitureCustomSuiteData", "HomeBlockFieldData", "HomePlantFieldData");

    private Protocol48() {}

    private static final class Bundle {
        Map<String, MessageRule> messages;
    }

    private static final class MessageRule {
        int opcode;
        int oldOpcode;
        Map<Integer, FieldRule> fields;
    }

    private static final class FieldRule {
        int to;
        String child;
        boolean map;
        int wire;
        boolean packed;
    }

    private static Map<String, MessageRule> load() {
        try (var stream = Protocol48.class.getResourceAsStream("/proto48/runtime.json")) {
            if (stream == null) throw new IllegalStateException("Missing 4.8 protocol rules");
            return Collections.unmodifiableMap(new Gson().fromJson(
                    new InputStreamReader(stream, StandardCharsets.UTF_8), Bundle.class).messages);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static Map<Integer, String> oldOpcodes() {
        var names = new HashMap<Integer, String>();
        var ambiguous = new HashSet<Integer>();
        MESSAGES.forEach((name, rule) -> {
            if (rule.oldOpcode > 1 && names.putIfAbsent(rule.oldOpcode, name) != null) ambiguous.add(rule.oldOpcode);
        });
        ambiguous.forEach(names::remove);
        return names;
    }

    public static int opcode(String name) {
        int combatOpcode = FairyTalesCombatMessages48.opcode(name);
        if (combatOpcode != 0) return combatOpcode;
        int toyOpcode = FairyTalesToyMessages48.opcode(name);
        if (toyOpcode != 0) return toyOpcode;
        int matchOpcode = MatchMessages48.opcode(name);
        if (matchOpcode != 0) return matchOpcode;
        int entryOpcode = ActivityEntryMessages48.opcode(name);
        if (entryOpcode != 0) return entryOpcode;
        int clientPlayOpcode = ClientPlayMessages48.opcode(name);
        if (clientPlayOpcode != 0) return clientPlayOpcode;
        int profileOpcode = ProfileMessages48.opcode(name);
        if (profileOpcode != 0) return profileOpcode;
        if (NATIVE_LOGIN.contains(name)) {
            return switch (name) {
                case "GetPlayerTokenReq" -> PacketOpcodes.GetPlayerTokenReq;
                case "GetPlayerTokenRsp" -> PacketOpcodes.GetPlayerTokenRsp;
                case "PlayerLoginReq" -> PacketOpcodes.PlayerLoginReq;
                default -> PacketOpcodes.PlayerLoginRsp;
            };
        }
        var rule = MESSAGES.get(name);
        return rule == null ? 0 : rule.opcode;
    }

    /** A new packet is required: broadcasts reuse packet instances across sessions. */
    public static BasePacket outbound(BasePacket packet) throws IOException {
        if (packet instanceof FairyTalesCombatMessages48.CombatPacket
                || packet instanceof FairyTalesToyMessages48.ToyPacket
                || packet instanceof MatchMessages48.MatchPacket
                || packet instanceof ProfileMessages48.PictureListPacket
                || packet instanceof ClientPlayMessages48.ClientPlayPacket
                || packet instanceof ExpeditionMessages53.ExpeditionPacket) return packet;
        String name = packet.getClass().getSimpleName();
        name = name.startsWith("Packet") ? name.substring(6) : OLD_OPCODES.get(packet.getOpcode());
        if ("Windy".equals(name)) name = "WindSeedClientNotify";
        if (name == null) return null;
        if (NATIVE_LOGIN.contains(name)) return packet;
        int id = opcode(name);
        if (id <= 1) return null;
        var result = new BasePacket(id, packet.shouldBuildHeader());
        result.setHeader(packet.getHeader());
        result.setUseDispatchKey(packet.useDispatchKey());
        result.shouldEncrypt = packet.shouldEncrypt;
        result.setData(translate(name, packet.getData(), false, 0));
        ActivityWireTrace48.sent(name, result.getData());
        return result;
    }

    public static byte[] outbound(String name, byte[] payload) throws IOException {
        return FairyTalesCombatMessages48.opcode(name) != 0 || FairyTalesToyMessages48.opcode(name) != 0 || MatchMessages48.opcode(name) != 0 || ProfileMessages48.opcode(name) != 0 || ClientPlayMessages48.opcode(name) != 0
                ? payload : translate(name, payload, false, 0);
    }

    public static byte[] inbound(String name, byte[] payload) throws IOException {
        return FairyTalesCombatMessages48.opcode(name) != 0 || FairyTalesToyMessages48.opcode(name) != 0 || MatchMessages48.opcode(name) != 0 || NATIVE_LOGIN.contains(name) || ActivityEntryMessages48.opcode(name) != 0 || ProfileMessages48.opcode(name) != 0
                || ClientPlayMessages48.opcode(name) != 0 || ExpeditionMessages53.nativeRequest(name)
                ? payload : translate(name, payload, true, 0);
    }

    private static byte[] translate(String name, byte[] payload, boolean reverse, int depth) throws IOException {
        if (depth > 64) throw new IOException("Protobuf nesting limit exceeded");
        if (payload == null || payload.length == 0) return new byte[0];
        var rule = MESSAGES.get(name);
        if (rule == null) throw new IOException("No 4.8 layout for " + name);
        var bytes = new ByteArrayOutputStream(payload.length);
        var out = CodedOutputStream.newInstance(bytes);
        boolean homeLayout = HOME_LAYOUTS.contains(name);
        var extras = reverse && homeLayout ? new ByteArrayOutputStream() : null;
        var extrasOut = extras == null ? null : CodedOutputStream.newInstance(extras);
        var in = CodedInputStream.newInstance(payload);
        for (int tag; (tag = in.readTag()) != 0;) {
            int number = tag >>> 3, wire = tag & 7;
            if (!reverse && homeLayout && number == HOME_LAYOUT_EXTRAS && wire == 2) {
                var original = com.google.protobuf.UnknownFieldSet.parseFrom(in.readByteArray());
                for (var extra : original.asMap().entrySet()) {
                    // A mapped field is always emitted from the current editable model.
                    if (rule.fields.values().stream().noneMatch(f -> f.to == extra.getKey()))
                        extra.getValue().writeTo(extra.getKey(), out);
                }
                continue;
            }
            FieldRule field = null;
            int target = 0;
            if (reverse) {
                for (var entry : rule.fields.entrySet()) {
                    if (entry.getValue().to == number) {
                        field = entry.getValue();
                        target = entry.getKey();
                        break;
                    }
                }
            } else {
                field = rule.fields.get(number);
                if (field != null) target = field.to;
            }
            if (field == null || (wire != field.wire && !(field.packed && wire == 2))) {
                boolean skipped = reverse && homeLayout
                        ? in.skipField(tag, extrasOut) : in.skipField(tag);
                if (!skipped) throw new IOException("Unexpected protobuf group");
                continue;
            }
            switch (wire) {
                case 0 -> out.writeUInt64(target, in.readUInt64());
                case 1 -> out.writeFixed64(target, in.readFixed64());
                case 5 -> out.writeFixed32(target, in.readFixed32());
                case 2 -> {
                    byte[] value = in.readByteArray();
                    if (!field.child.isEmpty()) {
                        value = field.map ? translateMap(field.child, value, reverse, depth + 1)
                                : translate(field.child, value, reverse, depth + 1);
                    }
                    out.writeByteArray(target, value);
                }
                default -> throw new IOException("Unsupported protobuf wire type " + wire);
            }
        }
        if (extrasOut != null) {
            extrasOut.flush();
            if (extras.size() != 0) out.writeByteArray(HOME_LAYOUT_EXTRAS, extras.toByteArray());
        }
        out.flush();
        byte[] result = bytes.toByteArray();
        if (!reverse && name.equals("PersonalLineAllDataRsp")) {
            var completed = com.google.protobuf.UnknownFieldSet.parseFrom(payload).getField(60000);
            if (!completed.getVarintList().isEmpty()) {
                result = com.google.protobuf.UnknownFieldSet.parseFrom(result).toBuilder()
                        .addField(11, completed).build().toByteArray();
            }
        }
        return !reverse && name.equals("ActivityInfo") ? ActivityDetails48.complete(result, payload) : result;
    }

    /** Map entry tags 1/2 are fixed by protobuf; only message values need translation. */
    private static byte[] translateMap(String child, byte[] payload, boolean reverse, int depth) throws IOException {
        var in = CodedInputStream.newInstance(payload);
        var bytes = new ByteArrayOutputStream();
        var out = CodedOutputStream.newInstance(bytes);
        for (int tag; (tag = in.readTag()) != 0;) {
            if (tag == 18) out.writeByteArray(2, translate(child, in.readByteArray(), reverse, depth));
            else if (!in.skipField(tag, out)) throw new IOException("Unexpected map group");
        }
        out.flush();
        return bytes.toByteArray();
    }
}
