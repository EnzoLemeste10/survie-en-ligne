package fr.survieenligne;

import fr.survieenligne.command.CommandSender;
import fr.survieenligne.config.ServerConfig;
import fr.survieenligne.protocol.ProtocolConstants;
import fr.survieenligne.protocol.RegistryDataBuilder;
import fr.survieenligne.protocol.codec.PacketBuffer;
import fr.survieenligne.protocol.codec.PacketFramer;
import fr.survieenligne.protocol.nbt.NbtIO;
import fr.survieenligne.protocol.nbt.NbtTag;
import fr.survieenligne.protocol.nbt.NbtTag.NbtCompound;
import fr.survieenligne.server.MinecraftServer;
import fr.survieenligne.world.BlockPos;
import fr.survieenligne.world.BlockState;
import fr.survieenligne.world.Chunk;
import fr.survieenligne.world.ChunkPos;
import fr.survieenligne.world.ChunkStorage;
import fr.survieenligne.world.PerlinNoise;
import fr.survieenligne.world.WorldGenerator;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Suite complète de tests unitaires et d'intégration réseau End-to-End pour « Survie en ligne »
 * (zéro dépendance externe, exécutable directement avec le JDK 21).
 */
public final class SurvieServerTestSuite {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        System.out.println("=== Suite de tests — Survie en ligne (Java 21) ===");

        runTest("VarInt et VarLong (valeurs limites et négatifs)", SurvieServerTestSuite::testVarIntAndVarLong);
        runTest("BlockPos encodage/décodage 64-bit", SurvieServerTestSuite::testBlockPosPacking);
        runTest("PacketFramer sans compression et avec Zlib", SurvieServerTestSuite::testPacketFramerAndZlib);
        runTest("NBT binaire réseau & registres 1.20.4", SurvieServerTestSuite::testNbtAndRegistries);
        runTest("PerlinNoise déterministe et WorldGenerator Survie", SurvieServerTestSuite::testWorldGeneration);
        runTest("Chunk encodage réseau et persistance GZIP", SurvieServerTestSuite::testChunkPersistenceAndEncoding);
        runTest("Intégration TCP : Server List Ping (SLP 1.20.4)", SurvieServerTestSuite::testServerListPing);
        runTest("Intégration Multijoueur + Blocs + Chat + Dashboard Web", SurvieServerTestSuite::testFullMultiplayerAndWebDashboard);

        System.out.printf("%nRésultat : %d réussi(s), %d échoué(s)%n", passed, failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    @FunctionalInterface
    private interface TestAction {
        void run() throws Exception;
    }

    private static void runTest(String name, TestAction action) {
        long start = System.currentTimeMillis();
        try {
            action.run();
            passed++;
            System.out.printf("  [OK] %s (%d ms)%n", name, System.currentTimeMillis() - start);
        } catch (Throwable t) {
            failed++;
            System.out.printf("  [ECHEC] %s : %s%n", name, t.getMessage());
            t.printStackTrace(System.out);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(msg + " — attendu: " + expected + ", obtenu: " + actual);
        }
    }

    private static void assertTrue(boolean condition, String msg) {
        if (!condition) {
            throw new AssertionError(msg);
        }
    }

    // ==================== TESTS UNITAIRES ====================

    private static void testVarIntAndVarLong() throws IOException {
        int[] intCases = {0, 1, 2, 127, 128, 255, 25565, 2097151, Integer.MAX_VALUE, -1, -2147483648};
        PacketBuffer writer = new PacketBuffer();
        for (int v : intCases) writer.writeVarInt(v);

        PacketBuffer reader = new PacketBuffer(writer.toByteArray());
        for (int expected : intCases) {
            assertEquals(expected, reader.readVarInt(), "VarInt mismatch");
        }

        long[] longCases = {0L, 1L, 128L, 9999999999L, Long.MAX_VALUE, -1L, Long.MIN_VALUE};
        PacketBuffer lw = new PacketBuffer();
        for (long v : longCases) lw.writeVarLong(v);

        PacketBuffer lr = new PacketBuffer(lw.toByteArray());
        for (long expected : longCases) {
            assertEquals(expected, lr.readVarLong(), "VarLong mismatch");
        }
    }

    private static void testBlockPosPacking() {
        BlockPos[] cases = {
                new BlockPos(0, 0, 0),
                new BlockPos(123, 64, -456),
                new BlockPos(-10000, -64, 25000),
                new BlockPos(33554431, 319, -33554432)
        };
        for (BlockPos pos : cases) {
            long packed = pos.toPackedLong();
            BlockPos decoded = BlockPos.fromPackedLong(packed);
            assertEquals(pos, decoded, "BlockPos packed roundtrip");
        }
    }

    private static void testPacketFramerAndZlib() throws IOException {
        byte[] largePayload = "SurvieEnLigne-Minecraft-Java21-".repeat(40).getBytes();

        // Sans compression
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        PacketFramer.writePacket(rawOut, 0x25, largePayload, -1);
        PacketFramer.RawPacket rawRead = PacketFramer.readPacket(new ByteArrayInputStream(rawOut.toByteArray()), -1);
        assertEquals(0x25, rawRead.packetId(), "Packet ID non compressé");
        assertEquals(largePayload.length, rawRead.payload().length, "Taille payload non compressée");

        // Avec compression Zlib (seuil 64 octets)
        ByteArrayOutputStream compOut = new ByteArrayOutputStream();
        PacketFramer.writePacket(compOut, 0x25, largePayload, 64);
        assertTrue(compOut.size() < largePayload.length / 2, "La compression Zlib doit réduire fortement la taille");
        PacketFramer.RawPacket compRead = PacketFramer.readPacket(new ByteArrayInputStream(compOut.toByteArray()), 64);
        assertEquals(0x25, compRead.packetId(), "Packet ID compressé");
        assertEquals(largePayload.length, compRead.payload().length, "Taille payload après décompression");
    }

    private static void testNbtAndRegistries() throws IOException {
        NbtCompound registry = RegistryDataBuilder.getRegistryCodec();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        NbtIO.writeNetwork(new DataOutputStream(bos), registry);

        NbtTag decoded = NbtIO.readNetwork(new DataInputStream(new ByteArrayInputStream(bos.toByteArray())));
        assertTrue(decoded instanceof NbtCompound, "Le registre décodé doit être un NbtCompound");
        NbtCompound root = (NbtCompound) decoded;
        assertTrue(root.get("minecraft:dimension_type") != null, "dimension_type manquant");
        assertTrue(root.get("minecraft:worldgen/biome") != null, "biome manquant");
        assertTrue(root.get("minecraft:chat_type") != null, "chat_type manquant");
        assertTrue(root.get("minecraft:damage_type") != null, "damage_type manquant");
    }

    private static void testWorldGeneration() {
        PerlinNoise n1 = new PerlinNoise(421337L);
        PerlinNoise n2 = new PerlinNoise(421337L);
        assertEquals(n1.octaveNoise(1.5, -2.3, 4, 0.5, 2.0), n2.octaveNoise(1.5, -2.3, 4, 0.5, 2.0),
                "PerlinNoise doit être déterministe");

        WorldGenerator gen = new WorldGenerator(421337L, "SURVIVAL");
        Chunk chunk = gen.generateChunk(new ChunkPos(0, 0));
        assertEquals(BlockState.BEDROCK, chunk.getBlock(8, 0, 8), "Y=0 doit être de la bedrock");
        int topY = chunk.getHighestY(8, 8);
        assertTrue(topY >= 46 && topY <= 125, "Altitude de surface cohérente : " + topY);
    }

    private static void testChunkPersistenceAndEncoding() throws IOException {
        Path tempDir = Files.createTempDirectory("survie-chunk-test");
        try {
            WorldGenerator gen = new WorldGenerator(12345L, "FLAT");
            Chunk chunk = gen.generateChunk(new ChunkPos(2, -3));
            chunk.setBlock(4, 70, 5, BlockState.COBBLESTONE, true);
            assertTrue(chunk.isDirty(), "Le chunk modifié doit être marqué dirty");

            byte[] encoded = chunk.encodePacketPayload();
            assertTrue(encoded.length > 1000, "Payload Chunk Data doit être valide");

            ChunkStorage storage = new ChunkStorage(tempDir);
            storage.saveChunk(chunk);
            assertTrue(!chunk.isDirty(), "Le chunk ne doit plus être dirty après sauvegarde");

            Chunk reloaded = storage.loadChunk(new ChunkPos(2, -3)).orElseThrow();
            assertEquals(BlockState.COBBLESTONE, reloaded.getBlock(4, 70, 5), "Bloc sauvegardé doit être rechargé");
            assertEquals(BlockState.GRASS_BLOCK, reloaded.getBlock(0, 63, 0), "Terrain plat intact");
        } finally {
            deleteQuietly(tempDir);
        }
    }

    // ==================== TESTS D'INTÉGRATION RÉSEAU ====================

    private static void testServerListPing() throws Exception {
        Path tempDir = Files.createTempDirectory("survie-slp-test");
        ServerConfig cfg = new ServerConfig(0, "Test MOTD Survie", 25, 2, "FLAT", 99L, "SURVIVAL", false, 0, -1, 120, tempDir);
        MinecraftServer server = new MinecraftServer(cfg, false, false);
        try {
            server.start();
            try (Socket socket = new Socket("127.0.0.1", server.minecraftPort())) {
                socket.setSoTimeout(4000);
                var in = new BufferedInputStream(socket.getInputStream());
                var out = new BufferedOutputStream(socket.getOutputStream());

                // Handshake Status (nextState = 1)
                PacketBuffer hs = new PacketBuffer()
                        .writeVarInt(ProtocolConstants.PROTOCOL_VERSION)
                        .writeString("localhost")
                        .writeShort(server.minecraftPort())
                        .writeVarInt(1);
                PacketFramer.writePacket(out, ProtocolConstants.C2S_HANDSHAKE, hs.toByteArray(), -1);
                PacketFramer.writePacket(out, ProtocolConstants.C2S_STATUS_REQUEST, new byte[0], -1);

                PacketFramer.RawPacket statusResp = PacketFramer.readPacket(in, -1);
                assertEquals(ProtocolConstants.S2C_STATUS_RESPONSE, statusResp.packetId(), "Status Response ID");
                String json = new PacketBuffer(statusResp.payload()).readString(32767);
                assertTrue(json.contains("Test MOTD Survie"), "MOTD présent dans la réponse SLP");
                assertTrue(json.contains("\"protocol\":765"), "Protocole 765 présent dans SLP");

                long pingToken = 987654321L;
                PacketFramer.writePacket(out, ProtocolConstants.C2S_PING_REQUEST,
                        new PacketBuffer().writeLong(pingToken).toByteArray(), -1);
                PacketFramer.RawPacket pong = PacketFramer.readPacket(in, -1);
                assertEquals(ProtocolConstants.S2C_PING_RESPONSE, pong.packetId(), "Pong packet ID");
                assertEquals(pingToken, new PacketBuffer(pong.payload()).readLong(), "Pong token identique");
            }
        } finally {
            server.stop();
            deleteQuietly(tempDir);
        }
    }

    private static void testFullMultiplayerAndWebDashboard() throws Exception {
        Path tempDir = Files.createTempDirectory("survie-e2e-test");
        ServerConfig cfg = new ServerConfig(0, "Survie E2E", 10, 2, "SURVIVAL", 421337L, "SURVIVAL", true, 0, 256, 120, tempDir);
        MinecraftServer server = new MinecraftServer(cfg, false, false);
        try {
            server.start();
            int mcPort = server.minecraftPort();
            int webPort = server.webPort();

            try (TestMcClient alice = TestMcClient.connect("Alice", mcPort);
                 TestMcClient bob = TestMcClient.connect("Bob", mcPort)) {

                // Attendre que les 2 joueurs soient enregistrés côté serveur
                waitUntil(() -> server.onlinePlayers().size() == 2, 3000);
                assertEquals(2, server.onlinePlayers().size(), "2 joueurs doivent être en ligne");

                // Alice envoie un message de chat
                alice.sendChat("Bonjour Bob depuis Survie en ligne !");
                waitUntil(() -> server.logger().recentLogs(50).stream()
                        .anyMatch(e -> e.message().contains("Bonjour Bob")), 3000);

                // Alice pose un bloc de cobblestone puis le casse
                BlockPos target = new BlockPos(10, 80, 10);
                alice.placeBlockOnFace(new BlockPos(10, 79, 10), 1); // face +Y => (10, 80, 10)
                waitUntil(() -> server.world().getBlock(10, 80, 10) == BlockState.COBBLESTONE, 3000);
                assertEquals(BlockState.COBBLESTONE, server.world().getBlock(10, 80, 10), "Bloc posé en Cobblestone");

                alice.breakBlock(target);
                waitUntil(() -> server.world().getBlock(10, 80, 10) == BlockState.AIR, 3000);
                assertEquals(BlockState.AIR, server.world().getBlock(10, 80, 10), "Bloc cassé en Air");

                // Vérification CommandManager
                List<String> cmdOut = new ArrayList<>();
                CommandSender testSender = new CommandSender() {
                    @Override public String name() { return "Test"; }
                    @Override public void sendMessage(String m) { cmdOut.add(m); }
                };
                server.commandManager().execute(testSender, "/list");
                assertTrue(cmdOut.stream().anyMatch(s -> s.contains("Alice") && s.contains("Bob")),
                        "/list doit afficher Alice et Bob");

                // Vérification Dashboard Web HTTP (HTML, /api/status, /api/world/map, POST /api/command)
                HttpClient http = HttpClient.newHttpClient();
                HttpResponse<String> htmlRes = http.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + webPort + "/")).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, htmlRes.statusCode(), "GET / doit retourner 200");
                assertTrue(htmlRes.body().contains("Survie en ligne"), "Titre présent sur le dashboard HTML");

                HttpResponse<String> statusRes = http.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + webPort + "/api/status")).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, statusRes.statusCode(), "GET /api/status doit retourner 200");
                assertTrue(statusRes.body().contains("\"onlinePlayers\":2"), "API status doit reporter 2 joueurs");
                assertTrue(statusRes.body().contains("\"Alice\""), "API status doit inclure Alice");

                HttpResponse<String> mapRes = http.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + webPort + "/api/world/map")).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, mapRes.statusCode(), "GET /api/world/map doit retourner 200");
                assertTrue(mapRes.body().contains("\"size\":96"), "Carte 96x96 renvoyée");

                HttpResponse<String> cmdRes = http.send(
                        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + webPort + "/api/command"))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString("{\"command\":\"time night\"}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, cmdRes.statusCode(), "POST /api/command doit retourner 200");
                assertTrue(server.world().timeOfDay() >= 13000L, "La commande web /time night doit modifier l'heure");
            }

            waitUntil(() -> server.onlinePlayers().isEmpty(), 3000);
            assertEquals(0, server.onlinePlayers().size(), "Tous les joueurs doivent être déconnectés proprement");
        } finally {
            server.stop();
            deleteQuietly(tempDir);
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(25);
        }
    }

    private static void deleteQuietly(Path root) {
        try (var stream = Files.walk(root)) {
            stream.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }

    /** Client minimaliste implémentant le protocole Minecraft 1.20.4 (avec compression) pour les tests E2E. */
    private static final class TestMcClient implements AutoCloseable {
        private final Socket socket;
        private final BufferedInputStream in;
        private final BufferedOutputStream out;
        private int compressionThreshold = -1;

        private TestMcClient(Socket socket) throws IOException {
            this.socket = socket;
            this.socket.setSoTimeout(4000);
            this.in = new BufferedInputStream(socket.getInputStream());
            this.out = new BufferedOutputStream(socket.getOutputStream());
        }

        static TestMcClient connect(String username, int port) throws IOException {
            TestMcClient c = new TestMcClient(new Socket("127.0.0.1", port));
            // Handshake -> LOGIN
            PacketFramer.writePacket(c.out, ProtocolConstants.C2S_HANDSHAKE,
                    new PacketBuffer().writeVarInt(ProtocolConstants.PROTOCOL_VERSION)
                            .writeString("127.0.0.1").writeShort(port).writeVarInt(2).toByteArray(),
                    c.compressionThreshold);
            // Login Start
            PacketFramer.writePacket(c.out, ProtocolConstants.C2S_LOGIN_START,
                    new PacketBuffer().writeString(username).writeUuid(UUID.randomUUID()).toByteArray(),
                    c.compressionThreshold);

            // Lecture jusqu'à Login Success (gère Set Compression si activé)
            while (true) {
                PacketFramer.RawPacket pkt = PacketFramer.readPacket(c.in, c.compressionThreshold);
                if (pkt.packetId() == ProtocolConstants.S2C_SET_COMPRESSION) {
                    c.compressionThreshold = new PacketBuffer(pkt.payload()).readVarInt();
                } else if (pkt.packetId() == ProtocolConstants.S2C_LOGIN_SUCCESS) {
                    break;
                } else {
                    throw new IOException("Paquet Login inattendu : 0x" + Integer.toHexString(pkt.packetId()));
                }
            }
            PacketFramer.writePacket(c.out, ProtocolConstants.C2S_LOGIN_ACKNOWLEDGED, new byte[0], c.compressionThreshold);

            // Phase Configuration
            while (true) {
                PacketFramer.RawPacket pkt = PacketFramer.readPacket(c.in, c.compressionThreshold);
                if (pkt.packetId() == ProtocolConstants.S2C_CONFIG_FINISH) {
                    PacketFramer.writePacket(c.out, ProtocolConstants.C2S_CONFIG_FINISH_ACK, new byte[0], c.compressionThreshold);
                    break;
                }
            }

            // Drainer les paquets entrants en arrière-plan pour éviter tout blocage TCP
            Thread.ofVirtual().start(() -> {
                try {
                    while (!c.socket.isClosed()) {
                        PacketFramer.readPacket(c.in, c.compressionThreshold);
                    }
                } catch (IOException ignored) {}
            });
            return c;
        }

        void sendChat(String msg) throws IOException {
            PacketFramer.writePacket(out, ProtocolConstants.C2S_PLAY_CHAT_MESSAGE,
                    new PacketBuffer().writeString(msg).toByteArray(), compressionThreshold);
        }

        void placeBlockOnFace(BlockPos clicked, int face) throws IOException {
            PacketBuffer buf = new PacketBuffer()
                    .writeVarInt(0)
                    .writePosition(clicked)
                    .writeVarInt(face)
                    .writeFloat(0.5f).writeFloat(0.5f).writeFloat(0.5f)
                    .writeBoolean(false)
                    .writeVarInt(1);
            PacketFramer.writePacket(out, ProtocolConstants.C2S_PLAY_USE_ITEM_ON, buf.toByteArray(), compressionThreshold);
        }

        void breakBlock(BlockPos pos) throws IOException {
            PacketBuffer buf = new PacketBuffer()
                    .writeVarInt(2) // Finished digging
                    .writePosition(pos)
                    .writeByte(1)
                    .writeVarInt(2);
            PacketFramer.writePacket(out, ProtocolConstants.C2S_PLAY_PLAYER_ACTION, buf.toByteArray(), compressionThreshold);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
