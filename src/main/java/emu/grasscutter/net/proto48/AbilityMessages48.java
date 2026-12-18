package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AbilityMetaReInitOverrideMapOuterClass.AbilityMetaReInitOverrideMap;
import emu.grasscutter.net.proto.AbilityMetaSetKilledStateOuterClass.AbilityMetaSetKilledState;
import emu.grasscutter.net.proto.AbilityScalarTypeOuterClass.AbilityScalarType;
import emu.grasscutter.net.proto.AbilityScalarValueEntryOuterClass.AbilityScalarValueEntry;
import java.io.IOException;

/** Decode opaque ability payloads for the server while retaining the original bytes for relays. */
public final class AbilityMessages48 {
    private AbilityMessages48() {}

    public static AbilityInvokeEntry forServer(AbilityInvokeEntry entry) throws IOException {
        ByteString data = entry.getAbilityData();
        data =
                switch (entry.getArgumentType()) {
                    case ABILITY_INVOKE_ARGUMENT_META_OVERRIDE_PARAM,
                            ABILITY_INVOKE_ARGUMENT_META_GLOBAL_FLOAT_VALUE -> scalar(data).toByteString();
                    case ABILITY_INVOKE_ARGUMENT_META_REINIT_OVERRIDEMAP -> {
                        var map =
                                AbilityMetaReInitOverrideMap.parseFrom(
                                        Protocol48.inbound("AbilityMetaReInitOverrideMap", data.toByteArray()));
                        var result = map.toBuilder().clearOverrideMap();
                        for (var value : map.getOverrideMapList()) result.addOverrideMap(floatValue(value));
                        yield result.build().toByteString();
                    }
                    case ABILITY_INVOKE_ARGUMENT_META_MODIFIER_CHANGE -> ByteString.copyFrom(
                            Protocol48.inbound("AbilityMetaModifierChange", data.toByteArray()));
                    case ABILITY_INVOKE_ARGUMENT_META_ADD_NEW_ABILITY -> ByteString.copyFrom(
                            Protocol48.inbound("AbilityMetaAddAbility", data.toByteArray()));
                    case ABILITY_INVOKE_ARGUMENT_META_SET_KILLED_SETATE -> {
                        // Captured 4.8 argument 11 uses bool field 1; the reference Java schema uses 6.
                        var values = UnknownFieldSet.parseFrom(data).getField(1).getVarintList();
                        boolean killed = !values.isEmpty() && values.get(values.size() - 1) != 0;
                        yield AbilityMetaSetKilledState.newBuilder().setKilled(killed).build().toByteString();
                    }
                    default -> data;
                };
        return entry.toBuilder().setAbilityData(data).build();
    }

    private static AbilityScalarValueEntry scalar(ByteString data) throws IOException {
        return floatValue(
                AbilityScalarValueEntry.parseFrom(
                        Protocol48.inbound("AbilityScalarValueEntry", data.toByteArray())));
    }

    private static AbilityScalarValueEntry floatValue(AbilityScalarValueEntry value) {
        // 4.8 has only key + float_value, with an omitted float meaning zero.
        // The older model additionally requires the discriminator and oneof presence.
        return value.toBuilder()
                .setValueType(AbilityScalarType.ABILITY_SCALAR_TYPE_FLOAT)
                .setFloatValue(value.getFloatValue())
                .build();
    }

    public static void process(Player player, AbilityInvokeEntry entry) {
        try {
            player.getAbilityManager().onAbilityInvoke(forServer(entry));
        } catch (Exception exception) {
            // A server action failure must not drop the remaining valid events or the raw relay.
            Grasscutter.getLogger()
                    .debug(
                            "Unable to process 4.8 ability {} for entity {}",
                            entry.getArgumentTypeValue(),
                            entry.getEntityId(),
                            exception);
        }
    }
}
