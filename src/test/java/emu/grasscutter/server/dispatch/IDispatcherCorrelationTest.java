package emu.grasscutter.server.dispatch;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import org.java_websocket.WebSocket;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class IDispatcherCorrelationTest {
    private static final WebSocket AUTHENTICATED_SOCKET =
            (WebSocket)
                    Proxy.newProxyInstance(
                            WebSocket.class.getClassLoader(),
                            new Class<?>[] {WebSocket.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("getAttachment")) return Boolean.TRUE;
                                if (method.getName().equals("toString")) return "test socket";
                                if (method.getName().equals("hashCode")) {
                                    return System.identityHashCode(proxy);
                                }
                                if (method.getName().equals("equals")) return proxy == args[0];
                                return null;
                            });

    @Test
    void correlatedResponsesDoNotCrossCompleteRequestsWhenTheyArriveOutOfOrder() {
        var dispatcher = new TestDispatcher();
        var first = dispatcher.request("first");
        var second = dispatcher.request("second");

        String firstRequestId = dispatcher.sent.get(0).get("requestId").getAsString();
        String secondRequestId = dispatcher.sent.get(1).get("requestId").getAsString();
        assertNotEquals(firstRequestId, secondRequestId);

        dispatcher.receive(
                dispatcher.encodeMessage(200, response("second-result"), secondRequestId));
        dispatcher.receive(dispatcher.encodeMessage(200, response("first-result"), firstRequestId));

        assertEquals("first-result", first.join());
        assertEquals("second-result", second.join());
    }

    @Test
    void legacyResponseWithoutRequestIdCompletesOnlyOnePendingFuture() {
        var dispatcher = new TestDispatcher();
        var first = dispatcher.request("first");
        var second = dispatcher.request("second");

        dispatcher.receive(dispatcher.encodeMessage(200, response("legacy-first")));

        assertTrue(first.isDone());
        assertFalse(second.isDone());
        assertEquals("legacy-first", first.join());

        dispatcher.receive(dispatcher.encodeMessage(200, response("legacy-second")));
        assertEquals("legacy-second", second.join());
    }

    @Test
    void synchronousHandlerReplyEchoesTheInboundRequestId() {
        var dispatcher = new TestDispatcher();
        dispatcher.registerHandler(
                100, (socket, message) -> dispatcher.sendMessage(200, response("reply")));

        dispatcher.receive(dispatcher.encodeMessage(100, new JsonObject(), "peer-request-id"));

        assertEquals("peer-request-id", dispatcher.sent.get(0).get("requestId").getAsString());
    }

    private static JsonObject response(String value) {
        var response = new JsonObject();
        response.addProperty("value", value);
        return response;
    }

    private static final class TestDispatcher implements IDispatcher {
        private final Logger logger = LoggerFactory.getLogger(TestDispatcher.class);
        private final Map<Integer, BiConsumer<WebSocket, JsonElement>> handlers =
                new ConcurrentHashMap<>();
        private final ConcurrentMap<Integer, ConcurrentLinkedQueue<LegacyCallback>> callbacks =
                new ConcurrentHashMap<>();
        private final ConcurrentMap<String, PendingRequest<?>> pendingRequests =
                new ConcurrentHashMap<>();
        private final List<JsonObject> sent = new CopyOnWriteArrayList<>();

        @Override
        public void sendMessage(int packetId, Object message) {
            this.sent.add(this.encodeMessage(packetId, message));
        }

        @Override
        public void sendMessage(int packetId, Object message, String requestId) {
            this.sent.add(this.encodeMessage(packetId, message, requestId));
        }

        @Override
        public JsonObject decodeMessage(byte[] message) {
            return IDispatcher.JSON.fromJson(
                    new String(message, StandardCharsets.UTF_8), JsonObject.class);
        }

        void receive(JsonObject envelope) {
            byte[] bytes = IDispatcher.JSON.toJson(envelope).getBytes(StandardCharsets.UTF_8);
            this.handleMessage(AUTHENTICATED_SOCKET, bytes);
        }

        CompletableFuture<String> request(String name) {
            var request = new JsonObject();
            request.addProperty("name", name);
            return this.async(
                    request,
                    100,
                    200,
                    packet -> IDispatcher.decode(packet).get("value").getAsString());
        }

        @Override
        public Logger getLogger() {
            return this.logger;
        }

        @Override
        public Map<Integer, BiConsumer<WebSocket, JsonElement>> getHandlers() {
            return this.handlers;
        }

        @Override
        public ConcurrentMap<Integer, ConcurrentLinkedQueue<LegacyCallback>> getCallbacks() {
            return this.callbacks;
        }

        @Override
        public ConcurrentMap<String, PendingRequest<?>> getPendingRequests() {
            return this.pendingRequests;
        }
    }
}
