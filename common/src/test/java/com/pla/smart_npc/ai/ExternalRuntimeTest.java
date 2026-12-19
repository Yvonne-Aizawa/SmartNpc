package com.pla.smart_npc.ai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRuntimeTest {
    @TempDir Path directory;

    private AiConfig external() {
        AiConfig config = new AiConfig();
        config.externalRuntime = true;
        config.modelId = "qwen3.5:4b";
        return config;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void discoveryAndStartupChat(boolean authenticate) throws Exception {
        AiConfig config = external();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> methods = Collections.synchronizedList(new ArrayList<>());
        List<String> headers = Collections.synchronizedList(new ArrayList<>());
        List<JsonObject> chats = Collections.synchronizedList(new ArrayList<>());
        server.createContext("/v1/models", exchange -> {
            methods.add(exchange.getRequestMethod());
            headers.add(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, "{\"data\":[{\"id\":\"qwen3.5:4b\"}]}");
        });
        server.createContext("/v1/chat/completions", exchange -> {
            methods.add(exchange.getRequestMethod());
            headers.add(exchange.getRequestHeaders().getFirst("Authorization"));
            chats.add(JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
            JsonObject message = new JsonObject();
            message.addProperty("content", "{\"say\":\"ready\",\"emotion\":\"neutral\",\"action\":{\"type\":\"NONE\",\"target\":null,\"item\":null,\"count\":0}}");
            respond(exchange, "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":" + message + "}]}");
        });
        server.start();
        try {
            config.endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            if (authenticate) config.bearerTokenEnv = "TEST_BEARER";
            config.save(directory);
            try (var provider = new LlamaCppProvider(AiConfig.load(directory), name -> {
                assertEquals("TEST_BEARER", name);
                return "test-token";
            })) {
                provider.start();
            }
            assertEquals(List.of("GET", "POST"), methods);
            assertEquals(Collections.nCopies(2, authenticate ? "Bearer test-token" : null), headers);
            assertEquals(config.modelId, chats.getFirst().get("model").getAsString());
            assertEquals("json_schema", chats.getFirst().getAsJsonObject("response_format").get("type").getAsString());
            assertFalse(Files.readString(directory.resolve("ai.json")).contains("test-token"));

            config.modelId = "qwen3.5:latest";
            try (var provider = new LlamaCppProvider(config, name -> "test-token")) {
                assertThrows(IOException.class, provider::start);
            }
            assertEquals(List.of("GET", "POST", "GET"), methods);
            if (!authenticate) {
                try (var downloader = new AiModelDownloader(directory); var setup = new AiSetupManager(directory, downloader)) {
                    String selected = setup.state(true, true, "", "").join().selected();
                    assertTrue(setup.change(AiSetupManager.Action.USE, selected).join().reload());
                }
                try (var runtime = new AiRuntimeManager(directory, AiConfig.load(directory))) {
                    runtime.start().get(10, java.util.concurrent.TimeUnit.SECONDS);
                    assertTrue(runtime.isReady());
                }
                assertEquals(List.of("GET", "POST", "GET", "GET", "POST"), methods);
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void discoveryRejectsRedirects() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Location", "/redirected");
                exchange.sendResponseHeaders(302, -1);
            }
        });
        server.start();
        try {
            AiConfig config = external();
            config.endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            try (var provider = new LlamaCppProvider(directory, config)) {
                IOException error = assertThrows(IOException.class, provider::start);
                assertTrue(error.getMessage().contains("302"));
            }
        } finally {
            server.stop(0);
        }
    }

    private static void respond(HttpExchange exchange, String json) throws IOException {
        try (exchange) {
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    @Test
    void setupReloadWithoutCatalogOrGguf() throws Exception {
        AiConfig config = external();
        config.save(directory);
        try (var downloader = new AiModelDownloader(directory); var setup = new AiSetupManager(directory, downloader)) {
            var snapshot = setup.state(true, true, "", "").join();
            assertEquals(config.modelId, snapshot.selected());
            assertTrue(snapshot.models().isEmpty());
            assertTrue(setup.change(AiSetupManager.Action.USE, config.modelId).join().reload());
            assertTrue(AiConfig.load(directory).enabled);
            assertFalse(Files.exists(directory.resolve("models.json")));
            assertFalse(Files.exists(directory.resolve("models")));
        }
    }

    @Test
    void remotePolicyAndMissingSecret() {
        AiConfig config = external();
        config.endpoint = "http://192.168.1.5:11434";
        assertThrows(IllegalArgumentException.class, config::validate);
        config.allowRemoteEndpoint = true;
        config.validate();
        config.bearerTokenEnv = "TEST_BEARER";
        assertThrows(IllegalArgumentException.class, config::validate);
        config.endpoint = "https://ollama.example.org";
        config.validate();
        var error = assertThrows(IllegalArgumentException.class, () -> new LlamaCppProvider(config, name -> null));
        assertTrue(error.getMessage().contains("missing"));
        for (String endpoint : List.of("https://user:pass@host", "https://host?", "https://host/#", "https://host/v1")) {
            config.endpoint = endpoint;
            assertThrows(IllegalArgumentException.class, config::validate);
        }
    }

    @Test
    void tagsAreBoundedAndExternalOnly() {
        AiConfig config = external();
        config.modelId = "llama3.2:latest";
        config.validate();
        config.externalRuntime = false;
        assertThrows(IllegalArgumentException.class, config::validate);
        config.externalRuntime = true;
        for (String id : List.of("model:", ":tag", "a:b:c", "a".repeat(81))) {
            config.modelId = id;
            assertThrows(IllegalArgumentException.class, config::validate);
        }
        config.modelId = "valid";
        config.modelFile = "../outside.gguf";
        assertThrows(IllegalArgumentException.class, config::validate);
    }
}
