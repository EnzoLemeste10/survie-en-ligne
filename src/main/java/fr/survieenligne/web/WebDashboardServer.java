package fr.survieenligne.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import fr.survieenligne.command.CommandSender;
import fr.survieenligne.entity.Player;
import fr.survieenligne.logging.ServerLogger;
import fr.survieenligne.protocol.ProtocolConstants;
import fr.survieenligne.server.MinecraftServer;
import fr.survieenligne.server.ServerMetrics;
import fr.survieenligne.world.BlockPos;
import fr.survieenligne.world.BlockState;
import fr.survieenligne.world.Chunk;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/**
 * Serveur HTTP intégré (API JDK {@code com.sun.net.httpserver}) exposant un dashboard
 * d'administration temps réel pour « Survie en ligne » : métriques TPS/MSPT, carte 2D du monde,
 * joueurs en ligne, logs et exécution de commandes.
 */
public final class WebDashboardServer {

    private final MinecraftServer server;
    private final int requestedPort;
    private final byte[] dashboardHtmlBytes;

    private HttpServer httpServer;

    public WebDashboardServer(MinecraftServer server, int port) {
        this.server = server;
        this.requestedPort = port;
        this.dashboardHtmlBytes = loadDashboardHtml();
    }

    public void start() throws IOException {
        httpServer = HttpServer.create(new InetSocketAddress(requestedPort), 0);
        httpServer.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        httpServer.createContext("/", this::handleIndex);
        httpServer.createContext("/api/status", this::handleStatus);
        httpServer.createContext("/api/logs", this::handleLogs);
        httpServer.createContext("/api/world/map", this::handleWorldMap);
        httpServer.createContext("/api/command", this::handleCommand);

        httpServer.start();
    }

    public int boundPort() {
        return httpServer != null ? httpServer.getAddress().getPort() : requestedPort;
    }

    public void stop() {
        if (httpServer != null) {
            httpServer.stop(0);
        }
    }

    private void handleIndex(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendResponse(exchange, 405, "text/plain; charset=utf-8", "Method Not Allowed".getBytes(StandardCharsets.UTF_8));
            return;
        }
        sendResponse(exchange, 200, "text/html; charset=utf-8", dashboardHtmlBytes);
    }

    private void handleStatus(HttpExchange exchange) throws IOException {
        ServerMetrics m = server.metrics();
        StringBuilder playersJson = new StringBuilder("[");
        int idx = 0;
        for (Player p : server.onlinePlayers()) {
            if (idx++ > 0) playersJson.append(',');
            playersJson.append('{')
                    .append("\"name\":").append(JsonUtil.quote(p.name())).append(',')
                    .append("\"uuid\":").append(JsonUtil.quote(p.uuid().toString())).append(',')
                    .append("\"gameMode\":").append(JsonUtil.quote(p.gameMode().frenchLabel())).append(',')
                    .append("\"x\":").append(String.format(Locale.US, "%.2f", p.location().x())).append(',')
                    .append("\"y\":").append(String.format(Locale.US, "%.2f", p.location().y())).append(',')
                    .append("\"z\":").append(String.format(Locale.US, "%.2f", p.location().z())).append(',')
                    .append("\"pingMs\":").append(p.pingMs())
                    .append('}');
        }
        playersJson.append(']');

        StringBuilder historyJson = new StringBuilder("[");
        List<ServerMetrics.MetricSample> samples = m.history();
        for (int i = 0; i < samples.size(); i++) {
            if (i > 0) historyJson.append(',');
            ServerMetrics.MetricSample s = samples.get(i);
            historyJson.append(String.format(Locale.US, "{\"tps\":%.2f,\"mspt\":%.2f}", s.tps(), s.mspt()));
        }
        historyJson.append(']');

        String json = String.format(
                Locale.US,
                "{\"name\":\"Survie en ligne\",\"version\":%s,\"minecraftPort\":%d,\"tps\":%.2f,\"mspt\":%.2f,"
                        + "\"uptimeSeconds\":%d,\"onlinePlayers\":%d,\"maxPlayers\":%d,"
                        + "\"usedMemoryMb\":%d,\"maxMemoryMb\":%d,\"loadedChunks\":%d,"
                        + "\"seed\":%d,\"worldType\":%s,\"timeOfDay\":%d,"
                        + "\"packetsIn\":%d,\"packetsOut\":%d,\"players\":%s,\"tpsHistory\":%s}",
                JsonUtil.quote(ProtocolConstants.MINECRAFT_VERSION),
                server.minecraftPort(),
                m.currentTps(),
                m.averageMspt(),
                m.uptimeSeconds(),
                server.onlinePlayers().size(),
                server.config().maxPlayers(),
                m.usedMemoryMb(),
                m.maxMemoryMb(),
                server.world().loadedChunkCount(),
                server.world().seed(),
                JsonUtil.quote(server.world().worldType()),
                server.world().timeOfDay(),
                m.packetsIn(),
                m.packetsOut(),
                playersJson,
                historyJson
        );
        sendJson(exchange, 200, json);
    }

    private void handleLogs(HttpExchange exchange) throws IOException {
        List<ServerLogger.LogEntry> entries = server.logger().recentLogs(120);
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) sb.append(',');
            ServerLogger.LogEntry e = entries.get(i);
            sb.append('{')
                    .append("\"id\":").append(e.id()).append(',')
                    .append("\"time\":").append(JsonUtil.quote(e.time())).append(',')
                    .append("\"level\":").append(JsonUtil.quote(e.level().name())).append(',')
                    .append("\"message\":").append(JsonUtil.quote(e.message()))
                    .append('}');
        }
        sb.append(']');
        sendJson(exchange, 200, sb.toString());
    }

    private void handleWorldMap(HttpExchange exchange) throws IOException {
        // Grille 96x96 blocs (6x6 chunks) centrée autour du spawn
        int radiusChunks = 3;
        int size = radiusChunks * 2 * 16; // 96
        int originX = -radiusChunks * 16;
        int originZ = -radiusChunks * 16;
        BlockPos spawn = server.world().getSpawnPosition();

        StringBuilder colors = new StringBuilder("[");
        for (int gz = 0; gz < size; gz++) {
            int wz = originZ + gz;
            int cz = Math.floorDiv(wz, 16);
            int lz = Math.floorMod(wz, 16);
            for (int gx = 0; gx < size; gx++) {
                if (gz > 0 || gx > 0) colors.append(',');
                int wx = originX + gx;
                int cx = Math.floorDiv(wx, 16);
                int lx = Math.floorMod(wx, 16);
                Chunk chunk = server.world().getOrCreateChunk(cx, cz);
                int topState = chunk.getSurfaceBlock(lx, lz);
                colors.append(JsonUtil.quote(BlockState.mapColor(topState)));
            }
        }
        colors.append(']');

        String json = "{"
                + "\"size\":" + size + ","
                + "\"originX\":" + originX + ","
                + "\"originZ\":" + originZ + ","
                + "\"spawnX\":" + spawn.x() + ","
                + "\"spawnZ\":" + spawn.z() + ","
                + "\"colors\":" + colors
                + "}";
        sendJson(exchange, 200, json);
    }

    private void handleCommand(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Méthode POST requise\"}");
            return;
        }
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String command = JsonUtil.extractStringField(body, "command");
        if (command == null || command.isBlank()) {
            sendJson(exchange, 400, "{\"error\":\"Commande manquante\"}");
            return;
        }

        List<String> output = new ArrayList<>();
        CommandSender webSender = new CommandSender() {
            @Override
            public String name() { return "Dashboard"; }

            @Override
            public void sendMessage(String message) {
                output.add(message);
                server.logger().info("[Web] " + message);
            }
        };

        server.commandManager().execute(webSender, command);

        StringBuilder arr = new StringBuilder("[");
        for (int i = 0; i < output.size(); i++) {
            if (i > 0) arr.append(',');
            arr.append(JsonUtil.quote(output.get(i)));
        }
        arr.append(']');
        sendJson(exchange, 200, "{\"ok\":true,\"output\":" + arr + "}");
    }

    private void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        sendResponse(exchange, status, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private void sendResponse(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
        }
    }

    private static byte[] loadDashboardHtml() {
        try (InputStream in = WebDashboardServer.class.getResourceAsStream("/web/dashboard.html")) {
            if (in != null) {
                return in.readAllBytes();
            }
        } catch (IOException ignored) {}

        Path localPath = Path.of("src/main/resources/web/dashboard.html");
        if (Files.exists(localPath)) {
            try {
                return Files.readAllBytes(localPath);
            } catch (IOException ignored) {}
        }
        return "<html><body><h1>Survie en ligne</h1><p>dashboard.html introuvable dans le classpath.</p></body></html>"
                .getBytes(StandardCharsets.UTF_8);
    }
}
