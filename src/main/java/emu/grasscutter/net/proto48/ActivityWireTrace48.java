package emu.grasscutter.net.proto48;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import java.io.IOException;

/** Records the final native activity state, after translation, without authentication payloads. */
final class ActivityWireTrace48 {
    private ActivityWireTrace48() {}
    static void sent(String name, byte[] payload) {
        int tag = name.equals("ActivityInfoNotify") ? 11 : name.equals("GetActivityInfoRsp") ? 1 : 0;
        if (tag == 0) return;
        try {
            for (var value : UnknownFieldSet.parseFrom(payload).getField(tag).getLengthDelimitedList()) {
                var info = UnknownFieldSet.parseFrom(value);
                if (number(info,10) != 5200) continue;
                var states = info.getField(480).getLengthDelimitedList();
                var state = states.isEmpty() ? UnknownFieldSet.getDefaultInstance() : UnknownFieldSet.parseFrom(states.get(0));
                Grasscutter.getLogger().info(
                        "[BirdWire] {} cmd {} schedule {} current type {} level {} coin limit {} obtained {}",
                        name, Protocol48.opcode(name), number(info,8), number(state,15), number(state,11),
                        number(info,138), number(info,2042));
            }
        } catch (IOException exception) {
            Grasscutter.getLogger().warn("[BirdWire] Could not inspect native activity state", exception);
        }
    }
    private static long number(UnknownFieldSet message, int tag) {
        var list = message.getField(tag).getVarintList();
        return list.isEmpty() ? 0 : list.get(0);
    }
}
