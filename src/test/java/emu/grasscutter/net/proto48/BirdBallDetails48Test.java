package emu.grasscutter.net.proto48;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.UnknownFieldSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class BirdBallDetails48Test {
    @Test void correctCoinCapPreservesTheObtainedCounterAndExistingRealMultiplayerWins() throws Exception {
        var detail = UnknownFieldSet.newBuilder().addField(12, integerField(9)).build();
        var info = UnknownFieldSet.newBuilder().addField(1, integerField(4801))
                .addField(10, integerField(5200)).addField(138, integerField(17))
                .addField(2042, integerField(0)).addField(725, messageField(detail.toByteString())).build();
        var completed = UnknownFieldSet.parseFrom(BirdBallDetails48.complete(info.toByteArray(), new byte[0]));
        assertEquals(List.of(4294967295L), completed.getField(138).getVarintList());
        assertEquals(List.of(17L), completed.getField(2042).getVarintList());
        assertEquals(List.of(detail.toByteString()), completed.getField(725).getLengthDelimitedList());
    }

    @Test void anotherActivityIsNotGivenTheBirdBallCap() throws Exception {
        var info = UnknownFieldSet.newBuilder().addField(1, integerField(4802))
                .addField(10, integerField(2032)).addField(138, integerField(17)).build().toByteArray();
        assertArrayEquals(info, BirdBallDetails48.complete(info, new byte[0]));
    }
}
