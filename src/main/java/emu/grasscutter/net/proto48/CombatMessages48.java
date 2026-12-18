package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult;
import emu.grasscutter.net.proto.EvtBeingHitInfoOuterClass.EvtBeingHitInfo;
import java.io.IOException;

/** Retain the native animation hash omitted by the older editable combat model. */
public final class CombatMessages48 {
    // PJFLGCFCBDD.JGAJENMJFMK, verified against captured 4.8 hits and the raw descriptor.
    // The model has no field 1070. Keep this native field in its unknown fields for server use;
    // client relays continue to use the untouched CombatInvokeEntry, never this model message.
    private static final int ANIMATION_HASH = 1070;

    private CombatMessages48() {}

    public static EvtBeingHitInfo beingHit(ByteString nativeData) throws IOException {
        var result =
                EvtBeingHitInfo.parseFrom(Protocol48.inbound("EvtBeingHitInfo", nativeData.toByteArray()));
        var attacks = UnknownFieldSet.parseFrom(nativeData).getField(9).getLengthDelimitedList();
        var nativeAttack = UnknownFieldSet.newBuilder();
        // Singular protobuf messages merge when repeated on the wire.
        for (var attack : attacks) nativeAttack.mergeFrom(attack);
        var hash = nativeAttack.build().getField(ANIMATION_HASH).getVarintList();
        if (hash.isEmpty()) return result;
        var unknown =
                result.getAttackResult().getUnknownFields().toBuilder()
                        .addField(
                                ANIMATION_HASH,
                                UnknownFieldSet.Field.newBuilder().addVarint(hash.get(hash.size() - 1)).build());
        return result.toBuilder()
                .setAttackResult(result.getAttackResult().toBuilder().setUnknownFields(unknown.build()))
                .build();
    }

    public static int animationHash(AttackResult result) {
        var hashes = result.getUnknownFields().getField(ANIMATION_HASH).getVarintList();
        return hashes.isEmpty() ? 0 : (int) (long) hashes.get(hashes.size() - 1);
    }
}
