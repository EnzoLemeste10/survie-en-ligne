package fr.survieenligne.tools;

import fr.survieenligne.config.ServerConfig;
import fr.survieenligne.protocol.ProtocolConstants;
import fr.survieenligne.protocol.codec.PacketBuffer;
import fr.survieenligne.protocol.codec.PacketFramer;
import fr.survieenligne.server.MinecraftServer;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Outil de test de charge intégré simulant N clients Minecraft 1.20.4 réels
 * (Handshake -> Login -> Configuration -> Play -> Déplacements -> Chat) pour mesurer
 * les performances (TPS / MSPT / débit paquets) du serveur « Survie en ligne ».
 */
public final class LoadTestClient {

    private LoadTestClient() {}

    public static void runBenchmark(int botCount, int durationSeconds) throws Exception {
        Path tempWorld = Files.createTempDirectory("survie-bench-world");
        ServerConfig config = new ServerConfig(
                0,
                "Benchmark Survie en ligne",
                Math.max(50, botCount + 5),
                2,
                "SURVIVAL",
                421337L,
                "SURVIVAL",
                false,
                0,
                -1,
                300,
                tempWorld
        );

        MinecraftServer server = new MinecraftServer(config, false, false);
        server.start();
        int port = server.minecraftPort();

        System.out.printf(Locale.US,
                "=== Benchmark Survie en ligne : %d bots Minecraft 1.20.4 pendant %d s (port %d) ===%n",
                botCount, durationSeconds, port);

        CountDownLatch connectedLatch = new CountDownLatch(botCount);
        AtomicInteger chunksReceived = new AtomicInteger();
        AtomicInteger packetsReceived = new AtomicInteger();
        List<Thread> botThreads = new ArrayList<>();

        long startMs = System.currentTimeMillis();
        for (int i = 0; i < botCount; i++) {
            final int botIdx = i;
            Thread t = Thread.ofVirtual().name("bot-" + botIdx).start(() ->
                    runSingleBot("Bot_" + botIdx, port, durationSeconds, connectedLatch, chunksReceived, packetsReceived));
            botThreads.add(t);
        }

        boolean allConnected = connectedLatch.await(15, TimeUnit.SECONDS);
        long joinTimeMs = System.currentTimeMillis() - startMs;
        System.out.printf(Locale.US, "Connexion de %d/%d bots en %d ms%n",
                server.onlinePlayers().size(), botCount, joinTimeMs);

        for (int s = 1; s <= durationSeconds; s++) {
            Thread.sleep(1000);
            System.out.printf(Locale.US,
                    "[t+%ds] Joueurs : %d | TPS : %.2f | MSPT : %.2f ms | Chunks reçus : %d | Paquets serveur : %d%n",
                    s,
                    server.onlinePlayers().size(),
                    server.metrics().currentTps(),
                    server.metrics().averageMspt(),
                    chunksReceived.get(),
                    server.metrics().packetsIn() + server.metrics().packetsOut()
            );
        }

        for (Thread t : botThreads) {
            t.join(3000);
        }

        System.out.printf(Locale.US,
                "=== Résultat final : tousConnectés=%s | TPS moyen=%.2f | MSPT=%.2f ms | Paquets lus par bots=%d ===%n",
                allConnected, server.metrics().currentTps(), server.metrics().averageMspt(), packetsReceived.get());

        server.stop();
        deleteDirectoryQuietly(tempWorld);
    }

    private static void runSingleBot(
            String username,
            int port,
            int durationSeconds,
            CountDownLatch connectedLatch,
            AtomicInteger chunksReceived,
            AtomicInteger packetsReceived
    ) {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5000);
            var in = new BufferedInputStream(socket.getInputStream());
            var out = new BufferedOutputStream(socket.getOutputStream());

            // 1. Handshake (nextState = 2 LOGIN)
            PacketBuffer hs = new PacketBuffer()
                    .writeVarInt(ProtocolConstants.PROTOCOL_VERSION)
                    .writeString("127.0.0.1")
                    .writeShort(port)
                    .writeVarInt(2);
            PacketFramer.writePacket(out, ProtocolConstants.C2S_HANDSHAKE, hs.toByteArray(), -1);

            // 2. Login Start
            PacketBuffer loginStart = new PacketBuffer()
                    .writeString(username)
                    .writeUuid(UUID.randomUUID());
            PacketFramer.writePacket(out, ProtocolConstants.C2S_LOGIN_START, loginStart.toByteArray(), -1);

            // 3. Attendre Login Success -> envoyer Login Acknowledged
            PacketFramer.RawPacket loginResp = PacketFramer.readPacket(in, -1);
            if (loginResp.packetId() != ProtocolConstants.S2C_LOGIN_SUCCESS) {
                return;
            }
            PacketFramer.writePacket(out, ProtocolConstants.C2S_LOGIN_ACKNOWLEDGED, new byte[0], -1);

            // 4. Phase Configuration jusqu'à Finish Configuration
            while (true) {
                PacketFramer.RawPacket cfg = PacketFramer.readPacket(in, -1);
                packetsReceived.incrementAndGet();
                if (cfg.packetId() == ProtocolConstants.S2C_CONFIG_FINISH) {
                    PacketFramer.writePacket(out, ProtocolConstants.C2S_CONFIG_FINISH_ACK, new byte[0], -1);
                    break;
                }
            }

            // 5. Phase Play : lecteur asynchrone + envoi périodique de mouvements
            connectedLatch.countDown();
            long endTime = System.currentTimeMillis() + (durationSeconds * 1000L);

            Thread reader = Thread.ofVirtual().start(() -> {
                try {
                    while (!socket.isClosed() && System.currentTimeMillis() < endTime + 500) {
                        PacketFramer.RawPacket pkt = PacketFramer.readPacket(in, -1);
                        packetsReceived.incrementAndGet();
                        if (pkt.packetId() == ProtocolConstants.S2C_PLAY_CHUNK_DATA_LIGHT) {
                            chunksReceived.incrementAndGet();
                        } else if (pkt.packetId() == ProtocolConstants.S2C_PLAY_KEEP_ALIVE) {
                            long kaId = new PacketBuffer(pkt.payload()).readLong();
                            PacketBuffer kaResp = new PacketBuffer().writeLong(kaId);
                            PacketFramer.writePacket(out, ProtocolConstants.C2S_PLAY_KEEP_ALIVE, kaResp.toByteArray(), -1);
                        }
                    }
                } catch (IOException ignored) {}
            });

            double x = 8.5;
            double z = 8.5;
            int step = 0;
            while (System.currentTimeMillis() < endTime) {
                x += Math.cos(step * 0.25) * 0.35;
                z += Math.sin(step * 0.25) * 0.35;
                PacketBuffer move = new PacketBuffer()
                        .writeDouble(x).writeDouble(75.0).writeDouble(z)
                        .writeBoolean(true);
                PacketFramer.writePacket(out, ProtocolConstants.C2S_PLAY_SET_POSITION, move.toByteArray(), -1);
                step++;
                Thread.sleep(200);
            }
            socket.close();
            reader.join(1000);
        } catch (Exception ignored) {}
    }

    private static void deleteDirectoryQuietly(Path root) {
        try (var stream = Files.walk(root)) {
            stream.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }
}
