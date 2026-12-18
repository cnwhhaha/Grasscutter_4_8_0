package emu.grasscutter.server.packet.recv;

import static emu.grasscutter.config.Configuration.ACCOUNT;

import emu.grasscutter.*;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.LoginMessages;
import emu.grasscutter.server.event.game.PlayerCreationEvent;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.game.GameSession.SessionState;
import emu.grasscutter.server.packet.send.PacketGetPlayerTokenRsp;
import emu.grasscutter.utils.*;
import java.nio.ByteBuffer;
import java.security.Signature;
import javax.crypto.Cipher;

@Opcodes(PacketOpcodes.GetPlayerTokenReq)
public class HandlerGetPlayerTokenReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = LoginMessages.readTokenRequest(payload);
        String accountId = request.accountUid();
        if (accountId.isEmpty() || request.accountToken().isEmpty()) {
            Grasscutter.getLogger().warn("[TokenReq] Missing 4.8 account credentials");
            session.close();
            return;
        }

        var account = DispatchUtils.authenticate(accountId, request.accountToken());
        if (account == null) {
            Grasscutter.getLogger().warn("[TokenReq] Invalid account token");
            session.close();
            return;
        }
        session.setAccount(account);
        session.setClientPlatformType(request.platformType());

        // Kick existing player with same account
        boolean kicked = false;
        var exists = Grasscutter.getGameServer().getPlayerByAccountId(accountId);
        if (exists != null) {
            var existsSession = exists.getSession();
            if (existsSession != session) {
                existsSession.close();
                Grasscutter.getLogger().warn("Player {} was kicked due to duplicated login", account.getUsername());
                kicked = true;
            }
        }

        if (!kicked) {
            if (ACCOUNT.maxPlayer > -1
                    && Grasscutter.getGameServer().getPlayers().size() >= ACCOUNT.maxPlayer) {
                session.close();
                return;
            }
        }

        // Player creation and loading
        var event = new PlayerCreationEvent(session, Player.class);
        event.call();
        var player = DatabaseHelper.getPlayerByAccount(account, event.getPlayerClass());
        if (player == null) {
            var nextPlayerUid = DatabaseHelper.getNextPlayerId(session.getAccount().getReservedPlayerUid());
            player = event.getPlayerClass().getDeclaredConstructor(GameSession.class).newInstance(session);
            DatabaseHelper.generatePlayerUid(player, nextPlayerUid);
        }
        session.setPlayer(player);

        if (session.getAccount().isBanned()) {
            session.setState(SessionState.ACCOUNT_BANNED);
            session.send(new PacketGetPlayerTokenRsp(
                    session, 21, "FORBID_CHEATING_PLUGINS", session.getAccount().getBanEndTime()));
            return;
        }

        player.loadFromDatabase();
        session.setState(SessionState.WAITING_FOR_LOGIN);

        try {
            if (request.keyId() != 0) {
                sendTokenRspWithKeyExchange(session, request.keyId(), request.clientRandKey());
            } else {
                session.send(new PacketGetPlayerTokenRsp(session, 0));
            }
            // The token response uses the dispatch key. Subsequent traffic uses the session key.
            session.setUseSecretKey(true);
            Grasscutter.getLogger().info("[TokenReq] 4.8 token response queued for UID {}; waiting for PlayerLoginReq", player.getUid());
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("[TokenReq] RSA key exchange failed; check the client RSA patch and key ID", exception);
            session.close();
        }
    }

    private void sendTokenRspWithKeyExchange(GameSession session, int keyId, String clientRandKey)
            throws Exception {
        var clientKey = Crypto.EncryptionKeys.get(keyId);
        if (clientKey == null || clientRandKey.isEmpty()) {
            throw new IllegalArgumentException("Missing RSA key or client random key for key ID " + keyId);
        }
        var cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, Crypto.CUR_SIGNING_KEY);
        byte[] decrypted = cipher.doFinal(Utils.base64Decode(clientRandKey));
        if (decrypted.length != Long.BYTES) {
            throw new IllegalArgumentException("Client random seed must contain 8 bytes");
        }
        long clientSeed = ByteBuffer.wrap(decrypted).getLong();
        byte[] seedBytes = ByteBuffer.allocate(Long.BYTES)
                .putLong(session.getEncryptSeed() ^ clientSeed).array();
        cipher.init(Cipher.ENCRYPT_MODE, clientKey);
        byte[] encryptedSeed = cipher.doFinal(seedBytes);
        var signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(Crypto.CUR_SIGNING_KEY);
        signature.update(seedBytes);
        session.send(new PacketGetPlayerTokenRsp(
                session, Utils.base64Encode(encryptedSeed), Utils.base64Encode(signature.sign()), keyId));
    }
}
