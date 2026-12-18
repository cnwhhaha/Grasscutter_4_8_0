package emu.grasscutter.server.dispatch;

import static emu.grasscutter.config.Configuration.DISPATCH_INFO;

import com.google.gson.*;
import emu.grasscutter.utils.Crypto;
import emu.grasscutter.utils.JsonAdapters.ByteArrayAdapter;
import emu.grasscutter.utils.objects.JObject;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.java_websocket.WebSocket;
import org.slf4j.Logger;

public interface IDispatcher {
    Gson JSON =
            new GsonBuilder()
                    .disableHtmlEscaping()
                    .registerTypeAdapter(byte[].class, new ByteArrayAdapter())
                    .registerTypeAdapter(JObject.class, new JObject.Adapter())
                    .create();

    Function<JsonElement, JsonObject> DEFAULT_PARSER =
            (packet) -> IDispatcher.decode(packet, JsonObject.class);

    /**
     * Decodes an escaped JSON message.
     *
     * @param element The element to decode.
     * @return The decoded JSON object.
     */
    static JsonObject decode(JsonElement element) {
        return IDispatcher.decode(element, JsonObject.class);
    }

    /**
     * Decodes an escaped JSON message.
     *
     * @param element The element to decode.
     * @return The decoded JSON object.
     */
    static <T> T decode(JsonElement element, Class<T> type) {
        if (element.isJsonObject()) {
            return JSON.fromJson(element, type);
        } else {
            var data = element.getAsString();

            // Check if the element starts and ends with quotes.
            if (data.startsWith("\"") && data.endsWith("\"")) {
                // Remove the quotes.
                data = data.substring(1, data.length() - 1);
            }

            // Un-escape the data.
            data = data.replaceAll("\\\\\"", "\"");
            data = data.replaceAll("\\\\", "");

            // De-serialize the data.
            return JSON.fromJson(data, type);
        }
    }

    /**
     * Waits for a request from the other server to be fulfilled.
     *
     * @param request The request data.
     * @param requestId The request packet ID.
     * @param responseId the response packet ID.
     * @param parser The parser for the response data.
     * @return The fulfilled data, or null.
     * @param <T> The type of data to be returned.
     */
    default <T> T await(
            JsonObject request, int requestId, int responseId, Function<JsonElement, T> parser) {
        // Perform the setup for the request.
        var future = this.async(request, requestId, responseId, parser);

        try {
            // Try to return the value.
            return future.get(5L, TimeUnit.SECONDS);
        } catch (InterruptedException interruptedException) {
            future.cancel(false);
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ignored) {
            future.cancel(false);
            return null;
        }
    }

    /**
     * Registers a callback for a packet to be received. Sends a packet with the provided request.
     *
     * @param request The request object.
     * @param requestId The packet ID of the request packet.
     * @param responseId The packet ID of the response packet.
     * @return A promise containing the parsed JSON data.
     */
    default CompletableFuture<JsonObject> async(JsonObject request, int requestId, int responseId) {
        return this.async(request, requestId, responseId, DEFAULT_PARSER);
    }

    /**
     * Registers a callback for a packet to be received. Sends a packet with the provided request.
     *
     * @param request The request object.
     * @param requestId The packet ID of the request packet.
     * @param responseId The packet ID of the response packet.
     * @param parser The parser for the received data.
     * @return A promise containing the parsed JSON data.
     */
    default <T> CompletableFuture<T> async(
            JsonObject request, int requestId, int responseId, Function<JsonElement, T> parser) {
        String correlationId = UUID.randomUUID().toString();
        var future = new CompletableFuture<T>();
        var pending = new PendingRequest<>(responseId, parser, future);
        var legacyCallback = new LegacyCallback(correlationId, pending, null);
        pending.setLegacyCallback(legacyCallback);

        // Register both paths before sending: new peers reply by correlation ID, while older
        // peers can still complete one queued request with an uncorrelated response.
        this.getPendingRequests().put(correlationId, pending);
        this.getCallbacks()
                .computeIfAbsent(responseId, ignored -> new ConcurrentLinkedQueue<>())
                .add(legacyCallback);
        future.whenComplete(
                (ignored, error) -> {
                    this.getPendingRequests().remove(correlationId, pending);
                    var callbacks = this.getCallbacks().get(responseId);
                    if (callbacks != null) callbacks.remove(legacyCallback);
                });

        try {
            this.sendMessage(requestId, request, correlationId);
        } catch (RuntimeException exception) {
            future.completeExceptionally(exception);
        }

        return future;
    }

    /**
     * Internally used method to broadcast a packet.
     *
     * @param packetId The packet ID.
     * @param message The packet data.
     */
    void sendMessage(int packetId, Object message);

    /** Sends a request carrying an identifier that the peer must echo in its response. */
    void sendMessage(int packetId, Object message, String requestId);

    /**
     * Decodes a message from the client.
     *
     * @param message The message to decode.
     * @return The decoded message.
     */
    default JsonObject decodeMessage(byte[] message) {
        // Decrypt the message.
        Crypto.xor(message, DISPATCH_INFO.encryptionKey);
        // Deserialize the message.
        return JSON.fromJson(new String(message, StandardCharsets.UTF_8), JsonObject.class);
    }

    /**
     * Creates an encoded message.
     *
     * @param packetId The packet ID.
     * @param message The message data.
     * @return The encoded message.
     */
    default JsonObject encodeMessage(int packetId, Object message) {
        return this.encodeMessage(packetId, message, RequestContext.current());
    }

    /** Creates an envelope with an explicit request identifier. */
    default JsonObject encodeMessage(int packetId, Object message, String requestId) {
        // Create a message from the message data.
        var serverMessage = new JsonObject();
        serverMessage.addProperty("packetId", packetId);
        serverMessage.addProperty("message", JSON.toJson(message));
        if (requestId != null) serverMessage.addProperty("requestId", requestId);

        return serverMessage;
    }

    /**
     * Handles a message from the client.
     *
     * @param socket The socket the message was received from.
     * @param messageData The message data.
     */
    default void handleMessage(WebSocket socket, byte[] messageData) {
        // Decode the message.
        var decoded = this.decodeMessage(messageData);
        if (decoded == null) {
            this.getLogger().warn("Received invalid message.");
            socket.close();
            return;
        }

        // Get the packet ID.
        var packetId = decoded.get("packetId").getAsInt();
        // Get the packet data.
        var packetData = decoded.get("message");
        String requestId =
                decoded.has("requestId") && !decoded.get("requestId").isJsonNull()
                        ? decoded.get("requestId").getAsString()
                        : null;

        // Check to see if the client has authenticated.
        if (packetId != PacketIds.LoginNotify) {
            if (socket.getAttachment() instanceof Boolean authenticated) {
                if (!authenticated) {
                    this.getLogger().warn("Received packet ID {} from unauthenticated client.", packetId);
                    socket.close();
                    return;
                }
            } else return;
        }

        try {
            // Complete a correlated response only when both its request ID and response packet ID
            // match. A mismatched packet with a live ID is malformed and must not complete a future.
            if (requestId != null) {
                var pending = this.getPendingRequests().get(requestId);
                if (pending != null) {
                    if (pending.getResponsePacketId() != packetId) {
                        this.getLogger()
                                .warn(
                                        "Dispatch response packet {} did not match request {} (expected {}).",
                                        packetId,
                                        requestId,
                                        pending.getResponsePacketId());
                        return;
                    }
                    if (this.getPendingRequests().remove(requestId, pending)) {
                        this.removeLegacyCallback(pending);
                        pending.complete(packetData);
                    }
                    return;
                }
            }

            String previousRequestId = RequestContext.current();
            RequestContext.set(requestId);
            try {
                // Handle inbound requests while their ID is active so synchronous replies echo it.
                var handler = this.getHandlers().get(packetId);
                if (handler != null) handler.accept(socket, packetData);

                // An old peer has no request ID to match. Consume at most one live callback for
                // this packet, preserving compatibility without fanning one response out.
                if (requestId == null) this.consumeLegacyCallback(packetId, packetData);
            } finally {
                RequestContext.set(previousRequestId);
            }
        } catch (Exception exception) {
            this.getLogger().warn("Exception occurred while handling packet {}.", packetId);
            exception.printStackTrace();
        }
    }

    /**
     * Registers a message handler.
     *
     * @param packetId The packet ID to register.
     * @param handler The handler to register.
     */
    default void registerHandler(int packetId, BiConsumer<WebSocket, JsonElement> handler) {
        // Check if the packet ID is already registered.
        if (this.getHandlers().containsKey(packetId))
            throw new IllegalArgumentException("Packet ID already registered.");

        // Register the handler.
        this.getHandlers().put(packetId, handler);
    }

    /**
     * Registers a callback.
     *
     * @param packetId The packet ID to register.
     * @param callback The callback to register.
     */
    default void registerCallback(int packetId, Consumer<JsonElement> callback) {
        this.getCallbacks()
                .computeIfAbsent(packetId, ignored -> new ConcurrentLinkedQueue<>())
                .add(new LegacyCallback(null, null, callback));
    }

    private void consumeLegacyCallback(int packetId, JsonElement packetData) {
        var callbacks = this.getCallbacks().get(packetId);
        if (callbacks == null) return;

        LegacyCallback callback;
        while ((callback = callbacks.poll()) != null) {
            if (callback.getPendingRequest() == null) {
                callback.getCallback().accept(packetData);
                return;
            }

            var pending = callback.getPendingRequest();
            if (this.getPendingRequests().remove(callback.getRequestId(), pending)) {
                pending.complete(packetData);
                return;
            }
        }
    }

    private void removeLegacyCallback(PendingRequest<?> pending) {
        var callbacks = this.getCallbacks().get(pending.getResponsePacketId());
        if (callbacks != null && pending.getLegacyCallback() != null) {
            callbacks.remove(pending.getLegacyCallback());
        }
    }

    /**
     * Sends a server message to the client.
     *
     * @param data The data to send.
     * @param binary Whether the data is binary.
     */
    default void sendServerMessage(byte[] data, boolean binary) {
        var message =
                new JObject()
                        .add("binary", binary)
                        .add("data", Base64.getEncoder().encodeToString(data))
                        .gson();

        this.sendMessage(PacketIds.ServerMessageNotify, message);
    }

    /**
     * Sends a server message to the client. The data is sent as a string.
     *
     * @param data The data to send.
     */
    default void sendServerMessage(String data) {
        this.sendServerMessage(data.getBytes(), false);
    }

    /**
     * Sends a server message to the client. The data is sent as a byte array.
     *
     * @param data The data to send.
     */
    default void sendServerMessage(byte[] data) {
        this.sendServerMessage(data, true);
    }

    /**
     * Sends a server message to the client. The data is sent as a JSON object.
     *
     * @param data The data to send.
     */
    default void sendServerMessage(Object data) {
        this.sendServerMessage(JSON.toJson(data));
    }

    /**
     * @return The logger for the dispatcher.
     */
    Logger getLogger();

    /**
     * @return The message handlers.
     */
    Map<Integer, BiConsumer<WebSocket, JsonElement>> getHandlers();

    /**
     * @return The callbacks.
     */
    ConcurrentMap<Integer, ConcurrentLinkedQueue<LegacyCallback>> getCallbacks();

    /** Pending requests keyed by the unique request ID carried in the dispatch envelope. */
    ConcurrentMap<String, PendingRequest<?>> getPendingRequests();

    final class PendingRequest<T> {
        private final int responsePacketId;
        private final Function<JsonElement, T> parser;
        private final CompletableFuture<T> future;
        private LegacyCallback legacyCallback;

        PendingRequest(
                int responsePacketId, Function<JsonElement, T> parser, CompletableFuture<T> future) {
            this.responsePacketId = responsePacketId;
            this.parser = parser;
            this.future = future;
        }

        int getResponsePacketId() {
            return responsePacketId;
        }

        LegacyCallback getLegacyCallback() {
            return legacyCallback;
        }

        void setLegacyCallback(LegacyCallback legacyCallback) {
            this.legacyCallback = legacyCallback;
        }

        void complete(JsonElement response) {
            try {
                this.future.complete(this.parser.apply(response));
            } catch (RuntimeException exception) {
                this.future.completeExceptionally(exception);
            }
        }
    }

    final class LegacyCallback {
        private final String requestId;
        private final PendingRequest<?> pendingRequest;
        private final Consumer<JsonElement> callback;

        LegacyCallback(
                String requestId,
                PendingRequest<?> pendingRequest,
                Consumer<JsonElement> callback) {
            this.requestId = requestId;
            this.pendingRequest = pendingRequest;
            this.callback = callback;
        }

        String getRequestId() {
            return requestId;
        }

        PendingRequest<?> getPendingRequest() {
            return pendingRequest;
        }

        Consumer<JsonElement> getCallback() {
            return callback;
        }
    }

    final class RequestContext {
        private static final ThreadLocal<String> REQUEST_ID = new ThreadLocal<>();

        private RequestContext() {}

        static String current() {
            return REQUEST_ID.get();
        }

        static void set(String requestId) {
            if (requestId == null) REQUEST_ID.remove();
            else REQUEST_ID.set(requestId);
        }
    }
}
