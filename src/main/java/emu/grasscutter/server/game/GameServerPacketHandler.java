package emu.grasscutter.server.game;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.proto48.SceneHandshake48;
import emu.grasscutter.net.proto48.SocialTrace48;
import emu.grasscutter.server.event.game.ReceivePacketEvent;
import emu.grasscutter.server.game.GameSession.SessionState;
import it.unimi.dsi.fastutil.ints.*;

public final class GameServerPacketHandler {
    private final Int2ObjectMap<PacketHandler> handlers;

    public GameServerPacketHandler(Class<? extends PacketHandler> handlerClass) {
        this.handlers = new Int2ObjectOpenHashMap<>();

        this.registerHandlers(handlerClass);
    }

    public void registerPacketHandler(Class<? extends PacketHandler> handlerClass) {
        try {
            var opcode = handlerClass.getAnnotation(Opcodes.class);
            if (opcode == null || opcode.disabled()) {
                return;
            }

            String name = handlerClass.getSimpleName().substring("Handler".length());
            int wireOpcode = Protocol48.opcode(name);
            if (wireOpcode <= 1) return;

            var packetHandler = handlerClass.getDeclaredConstructor().newInstance();
            if (this.handlers.putIfAbsent(wireOpcode, packetHandler) != null) {
                throw new IllegalStateException("Duplicate 4.8 handler id " + wireOpcode);
            }
        } catch (Exception e) {
            Grasscutter.getLogger()
                    .warn("Unable to register handler {}.", handlerClass.getSimpleName(), e);
        }
    }

    public void registerHandlers(Class<? extends PacketHandler> handlerClass) {
        var handlerClasses = Grasscutter.reflector.getSubTypesOf(handlerClass);
        for (var obj : handlerClasses) {
            this.registerPacketHandler(obj);
        }

        // Debug
        Grasscutter.getLogger()
                .debug("Registered " + this.handlers.size() + " " + handlerClass.getSimpleName() + "s");
    }

    public void handle(GameSession session, int opcode, byte[] header, byte[] payload) {
        if (SceneHandshake48.isSceneRequest(opcode)) {
            if (session.getState() != SessionState.ACTIVE) return;
            try {
                session.getSceneHandshake48().handle(session, opcode, header, payload);
            } catch (Exception exception) {
                Grasscutter.getLogger().error("4.8 scene request failed (cmd={})", opcode, exception);
            }
            return;
        }
        PacketHandler handler = this.handlers.get(opcode);
        SocialTrace48.received(session, opcode, payload,
                handler == null ? "missing" : handler.getClass().getSimpleName());

        if (handler != null) {
            try {
                String requestName = handler.getClass().getSimpleName().substring("Handler".length());
                // Make sure session is ready for packets
                SessionState state = session.getState();

                if (requestName.equals("PingReq")) {
                    // Always continue if packet is ping request
                } else if (requestName.equals("GetPlayerTokenReq")) {
                    if (state != SessionState.WAITING_FOR_TOKEN) {
                        Grasscutter.getLogger()
                            .debug("[PH] GetPlayerTokenReq rejected: state=" + state
                                + " expected=WAITING_FOR_TOKEN");
                        return;
                    }
                } else if (state == SessionState.ACCOUNT_BANNED) {
                    session.close();
                    return;
                } else if (requestName.equals("PlayerLoginReq")) {
                    if (state != SessionState.WAITING_FOR_LOGIN) {
                        Grasscutter.getLogger()
                            .debug("[PH] PlayerLoginReq rejected: state=" + state
                                + " expected=WAITING_FOR_LOGIN");
                        return;
                    }
                } else if (requestName.equals("SetPlayerBornDataReq")) {
                    if (state != SessionState.PICKING_CHARACTER) {
                        Grasscutter.getLogger()
                            .debug("[PH] SetPlayerBornDataReq rejected: state=" + state
                                + " expected=PICKING_CHARACTER");
                        return;
                    }
                } else {
                    if (state != SessionState.ACTIVE) {
                        Grasscutter.getLogger()
                            .debug("[PH] Packet " + PacketOpcodesUtils.getOpcodeName(opcode)
                                + " rejected: state=" + state + " expected=ACTIVE");
                        return;
                    }
                }

                // Invoke event.
                ReceivePacketEvent event = new ReceivePacketEvent(session, opcode, payload);
                event.call();
                if (!event.isCanceled()) { // If event is not canceled, continue.
                    handler.handle(session, header, Protocol48.inbound(requestName, event.getPacketData()));
                } else {
                    SocialTrace48.cancelled(session, opcode);
                }
            } catch (Exception ex) {
                Grasscutter.getLogger()
                    .error("[PH] Handler exception for " + PacketOpcodesUtils.getOpcodeName(opcode)
                        + " (" + opcode + "): " + ex.getMessage(), ex);
            }
            return; // Packet successfully handled
        }

        // Log unhandled packets
        Grasscutter.getLogger()
            .debug("[PH] Unhandled packet: " + opcode
                + " (" + PacketOpcodesUtils.getOpcodeName(opcode) + ")"
                + " payloadLen=" + (payload != null ? payload.length : 0));
    }
}
