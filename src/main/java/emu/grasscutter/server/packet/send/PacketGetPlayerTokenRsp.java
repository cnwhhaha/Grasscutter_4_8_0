package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.LoginMessages;
import emu.grasscutter.server.game.GameSession;

public class PacketGetPlayerTokenRsp extends BasePacket {
    public PacketGetPlayerTokenRsp(GameSession session, int keyId) {
        this(session, null, null, keyId);
    }

    public PacketGetPlayerTokenRsp(GameSession session, int retcode, String message, int banEndTime) {
        super(PacketOpcodes.GetPlayerTokenRsp, true);
        this.setUseDispatchKey(true);
        this.setData(LoginMessages.tokenResponse(
                session.getPlayer().getUid(), session.getAccountId(), "", 0, 0,
                null, null, retcode, message));
    }

    public PacketGetPlayerTokenRsp(
            GameSession session, String encryptedSeed, String signature, int keyId) {
        super(PacketOpcodes.GetPlayerTokenRsp, true);
        this.setUseDispatchKey(true);
        this.setData(LoginMessages.tokenResponse(
                session.getPlayer().getUid(), session.getAccountId(), session.getAccount().getToken(),
                keyId, session.getEncryptSeed(), encryptedSeed, signature, 0, ""));
    }
}
