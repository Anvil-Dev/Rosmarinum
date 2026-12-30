package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.anvilcraft.resource.rosmarinum.Rosmarinum;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import org.jspecify.annotations.Nullable;

/**
 * 本地 Streamable HTTP JSON-RPC 2.0 MCP 服务端，仅监听回环地址并校验 Bearer Token。
 */
public final class McpServer implements AutoCloseable {
    private static final int MAX_REQUEST_BYTES = 2 * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    private static final Set<String> PROTOCOLS = Set.of("2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25");
    private final HttpServer server;
    private final byte[] authorization;
    private final String serverVersion;
    private final BiFunction<String, JsonObject, CompletableFuture<ToolResult>> handler;
    private final Semaphore calls = new Semaphore(8);
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    public McpServer(int port, String token, String serverVersion, GameBridge bridge) throws IOException {
        this(port, token, serverVersion, bridge::submit);
    }

    McpServer(int port, String token, BiFunction<String, JsonObject, CompletableFuture<ToolResult>> handler) throws IOException {
        this(port, token, "0.0.1", handler);
    }

    McpServer(
        int port,
        String token,
        String serverVersion,
        BiFunction<String, JsonObject, CompletableFuture<ToolResult>> handler
    ) throws IOException {
        this.serverVersion = serverVersion;
        this.handler = handler;
        this.authorization = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 16);
        this.server.createContext("/mcp", this::handle);
        this.server.setExecutor(workers);
        this.server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            try {
                if (!exchange.getRequestURI().getPath().equals("/mcp")) {
                    send(exchange, 404, null);
                    return;
                }
                if (exchange.getRequestHeaders().containsKey("Origin")) {
                    send(exchange, 403, null);
                    return;
                }
                String supplied = exchange.getRequestHeaders().getFirst("Authorization");
                if (supplied == null || !MessageDigest.isEqual(authorization, supplied.getBytes(StandardCharsets.UTF_8))) {
                    exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
                    send(exchange, 401, null);
                    return;
                }
                if (!exchange.getRequestMethod().equals("POST")) {
                    exchange.getResponseHeaders().set("Allow", "POST");
                    send(exchange, 405, null);
                    return;
                }
                String protocol = exchange.getRequestHeaders().getFirst("MCP-Protocol-Version");
                if (protocol != null && !PROTOCOLS.contains(protocol)) {
                    send(exchange, 400, error(JsonNull.INSTANCE, -32600, "Unsupported MCP protocol version"));
                    return;
                }
                if (!calls.tryAcquire()) {
                    send(exchange, 429, null);
                    return;
                }
                try {
                    byte[] body = exchange.getRequestBody().readNBytes(MAX_REQUEST_BYTES + 1);
                    if (body.length > MAX_REQUEST_BYTES) {
                        send(exchange, 413, null);
                        return;
                    }
                    JsonObject request;
                    try {
                        JsonElement parsed = JsonParser.parseString(new String(body, StandardCharsets.UTF_8));
                        if (!parsed.isJsonObject()) {
                            send(exchange, 400, error(JsonNull.INSTANCE, -32600, "Expected a JSON-RPC request object"));
                            return;
                        }
                        request = parsed.getAsJsonObject();
                    } catch (JsonParseException failure) {
                        send(exchange, 400, error(JsonNull.INSTANCE, -32700, "Invalid JSON"));
                        return;
                    }
                    handleRpc(exchange, request);
                } finally {
                    calls.release();
                }
            } catch (RuntimeException failure) {
                Rosmarinum.LOGGER.error("Unhandled error while serving MCP request", failure);
                if (exchange.getResponseCode() == -1) {
                    send(exchange, 500, error(JsonNull.INSTANCE, -32603, "Internal server error"));
                }
            }
        }
    }

    private void handleRpc(HttpExchange exchange, JsonObject request) throws IOException {
        JsonElement id = request.get("id");
        if (id != null && !(id.isJsonPrimitive() && (id.getAsJsonPrimitive().isString() || id.getAsJsonPrimitive().isNumber()))) {
            send(exchange, 400, error(JsonNull.INSTANCE, -32600, "Invalid request ID"));
            return;
        }
        if (!new JsonPrimitive("2.0").equals(request.get("jsonrpc"))
            || !(request.get("method") instanceof JsonPrimitive method) || !method.isString()) {
            send(exchange, 400, error(id, -32600, "Invalid JSON-RPC request"));
            return;
        }
        if (id == null) {
            send(exchange, 202, null);
            return;
        }
        try {
            if (request.has("params") && !request.get("params").isJsonObject()) {
                throw new IllegalArgumentException("params must be an object");
            }
            JsonObject params = request.has("params") ? request.getAsJsonObject("params") : new JsonObject();
            JsonObject result = switch (method.getAsString()) {
                case "initialize" -> initialize(params);
                case "ping" -> new JsonObject();
                case "tools/list" -> {
                    var list = new JsonObject();
                    list.add("tools", ToolCatalog.list());
                    yield list;
                }
                case "tools/call" -> call(params);
                default -> null;
            };
            if (result == null) {
                send(exchange, 200, error(id, -32601, "Unknown method"));
            } else {
                JsonObject response = envelope(id);
                response.add("result", result);
                send(exchange, 200, response);
            }
        } catch (IllegalArgumentException | IllegalStateException failure) {
            send(exchange, 200, error(id, -32602, failure.getMessage()));
        }
    }

    private JsonObject initialize(JsonObject params) {
        String requested = params.get("protocolVersion") instanceof JsonPrimitive version ? version.getAsString() : "";
        var result = new JsonObject();
        result.addProperty("protocolVersion", PROTOCOLS.contains(requested) ? requested : "2025-11-25");
        var capabilities = new JsonObject();
        capabilities.add("tools", new JsonObject());
        result.add("capabilities", capabilities);
        var serverInfo = new JsonObject();
        serverInfo.addProperty("name", Rosmarinum.MOD_ID);
        serverInfo.addProperty("version", serverVersion);
        result.add("serverInfo", serverInfo);
        return result;
    }

    private JsonObject call(JsonObject params) {
        if (!(params.get("name") instanceof JsonPrimitive name) || !name.isString()) {
            throw new IllegalArgumentException("name must be a string");
        }
        if (params.has("arguments") && !params.get("arguments").isJsonObject()) {
            throw new IllegalArgumentException("arguments must be an object");
        }
        JsonObject arguments = params.has("arguments") ? params.getAsJsonObject("arguments") : new JsonObject();
        CompletableFuture<ToolResult> pending = handler.apply(name.getAsString(), arguments);
        try {
            return pending.get(90, TimeUnit.SECONDS).toMcp();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            pending.cancel(false);
            return ToolResult.error("MCP server closed").toMcp();
        } catch (TimeoutException failure) {
            pending.cancel(false);
            return ToolResult.error("Minecraft did not finish the action within 90 seconds").toMcp();
        } catch (ExecutionException failure) {
            Rosmarinum.LOGGER.error("Minecraft MCP tool execution failed", failure);
            return ToolResult.error("Minecraft tool failed").toMcp();
        }
    }

    private static JsonObject envelope(@Nullable JsonElement id) {
        var response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", id == null ? JsonNull.INSTANCE : id);
        return response;
    }

    private static JsonObject error(@Nullable JsonElement id, int code, @Nullable String message) {
        JsonObject response = envelope(id);
        var data = new JsonObject();
        data.addProperty("code", code);
        data.addProperty("message", message == null ? "Unknown error" : message);
        response.add("error", data);
        return response;
    }

    private static void send(HttpExchange exchange, int status, @Nullable JsonObject response) throws IOException {
        if (response == null) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        byte[] bytes = GSON.toJson(response).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @Override
    public void close() {
        server.stop(0);
        workers.shutdownNow();
    }
}
