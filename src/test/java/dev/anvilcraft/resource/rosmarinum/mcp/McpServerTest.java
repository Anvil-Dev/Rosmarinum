package dev.anvilcraft.resource.rosmarinum.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

final class McpServerTest {
    private static final String TOKEN = "test-token-0123456789abcdefghijklmnopqrstuvwxyz";

    @Test
    void enforcesAuthOriginMethodAndProtocol() throws Exception {
        try (var server = new McpServer(0, TOKEN, (tool, args) -> CompletableFuture.completedFuture(ToolResult.ok(new JsonObject())))) {
            var client = HttpClient.newHttpClient();
            URI uri = URI.create("http://127.0.0.1:" + server.port() + "/mcp");

            var noAuth = client.send(
                HttpRequest.newBuilder(uri).POST(HttpRequest.BodyPublishers.ofString("{}")).build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(401, noAuth.statusCode());

            var withOrigin = client.send(
                HttpRequest.newBuilder(uri)
                    .header("Authorization", "Bearer " + TOKEN)
                    .header("Origin", "https://example.com")
                    .POST(HttpRequest.BodyPublishers.ofString("{}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(403, withOrigin.statusCode());

            var wrongMethod = client.send(
                HttpRequest.newBuilder(uri)
                    .header("Authorization", "Bearer " + TOKEN)
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(405, wrongMethod.statusCode());

            var badProtocol = client.send(
                HttpRequest.newBuilder(uri)
                    .header("Authorization", "Bearer " + TOKEN)
                    .header("MCP-Protocol-Version", "1999-01-01")
                    .POST(HttpRequest.BodyPublishers.ofString("{}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(400, badProtocol.statusCode());

            var wrongPath = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/other"))
                    .header("Authorization", "Bearer " + TOKEN)
                    .POST(HttpRequest.BodyPublishers.ofString("{}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(404, wrongPath.statusCode());
        }
    }

    @Test
    void handlesInitializePingToolsListToolsCallAndNotification() throws Exception {
        try (var server = new McpServer(0, TOKEN, "1.2.3", (tool, args) -> {
            var data = new JsonObject();
            data.addProperty("echo", tool);
            return CompletableFuture.completedFuture(ToolResult.ok(data));
        })) {
            var client = HttpClient.newHttpClient();
            URI uri = URI.create("http://127.0.0.1:" + server.port() + "/mcp");

            var initRes = post(client, uri, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-11-25\"}}");
            assertEquals(200, initRes.statusCode());
            JsonObject initResult = JsonParser.parseString(initRes.body()).getAsJsonObject().getAsJsonObject("result");
            assertEquals("2025-11-25", initResult.get("protocolVersion").getAsString());
            assertEquals("rosmarinum", initResult.getAsJsonObject("serverInfo").get("name").getAsString());
            assertEquals("1.2.3", initResult.getAsJsonObject("serverInfo").get("version").getAsString());

            var pingRes = post(client, uri, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"ping\"}");
            assertEquals(200, pingRes.statusCode());

            var listRes = post(client, uri, "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}");
            assertEquals(200, listRes.statusCode());
            assertTrue(JsonParser.parseString(listRes.body()).getAsJsonObject()
                .getAsJsonObject("result").getAsJsonArray("tools").size() > 0);

            var callRes = post(client, uri, "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"status\",\"arguments\":{}}}");
            assertEquals(200, callRes.statusCode());
            assertEquals("status", JsonParser.parseString(callRes.body()).getAsJsonObject()
                .getAsJsonObject("result").getAsJsonObject("structuredContent").get("echo").getAsString());

            var notificationRes = post(client, uri, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            assertEquals(202, notificationRes.statusCode());
        }
    }

    @Test
    void returnsInvalidJsonAndInternalErrorCodes() throws Exception {
        try (var server = new McpServer(0, TOKEN, (tool, args) -> {
            throw new UnsupportedOperationException("boom");
        })) {
            var client = HttpClient.newHttpClient();
            URI uri = URI.create("http://127.0.0.1:" + server.port() + "/mcp");

            var invalidJson = post(client, uri, "{broken");
            assertEquals(400, invalidJson.statusCode());
            assertEquals(-32700, JsonParser.parseString(invalidJson.body()).getAsJsonObject()
                .getAsJsonObject("error").get("code").getAsInt());

            var boom = post(client, uri, "{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"tools/call\",\"params\":{\"name\":\"status\",\"arguments\":{}}}");
            assertEquals(500, boom.statusCode());
            assertEquals(-32603, JsonParser.parseString(boom.body()).getAsJsonObject()
                .getAsJsonObject("error").get("code").getAsInt());
        }
    }

    private static HttpResponse<String> post(HttpClient client, URI uri, String body) throws Exception {
        return client.send(
            HttpRequest.newBuilder(uri)
                .header("Authorization", "Bearer " + TOKEN)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString()
        );
    }
}
