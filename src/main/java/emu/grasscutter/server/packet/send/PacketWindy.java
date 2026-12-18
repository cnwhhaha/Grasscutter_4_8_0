package emu.grasscutter.server.packet.send;

import com.google.protobuf.ByteString;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.WindSeedClientNotifyOuterClass.WindSeedClientNotify;
import java.io.IOException;
import java.io.UncheckedIOException;

public class PacketWindy extends BasePacket {
    public PacketWindy(String givenPath) {
        this(loadScript(givenPath));
    }

    public PacketWindy(byte[] script) {
        super(PacketOpcodes.WindSeedClientNotify);
        if (script == null || script.length == 0) throw new IllegalArgumentException("Empty Windy script");
        this.setData(WindSeedClientNotify.newBuilder().setAreaNotify(
                WindSeedClientNotify.AreaNotify.newBuilder().setAreaId(1).setAreaType(1)
                        .setAreaCode(ByteString.copyFrom(script))).build());
    }

    static byte[] loadScript(String name) {
        if (name == null || name.isBlank() || name.startsWith("/") || name.contains("..")
                || name.contains("\\")) throw new IllegalArgumentException("Invalid Windy script path");
        try (var input = PacketWindy.class.getResourceAsStream("/lua/" + name + ".luac")) {
            if (input == null) throw new IllegalArgumentException("Missing Windy script: " + name);
            return input.readAllBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
