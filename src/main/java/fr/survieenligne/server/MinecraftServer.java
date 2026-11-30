package fr.survieenligne.server;

import fr.survieenligne.command.CommandManager;
import fr.survieenligne.command.CommandSender;
import fr.survieenligne.config.ServerConfig;
import fr.survieenligne.entity.GameMode;
import fr.survieenligne.entity.Location;
import fr.survieenligne.entity.Player;
import fr.survieenligne.logging.ServerLogger;
import fr.survieenligne.network.ClientConnection;
import fr.survieenligne.network.NetworkServer;
import fr.survieenligne.protocol.ProtocolConstants;
import fr.survieenligne.web.JsonUtil;
import fr.survieenligne.web.WebDashboardServer;
import fr.survieenligne.world.BlockPos;
import fr.survieenligne.world.BlockState;
import fr.survieenligne.world.Chunk;
import fr.survieenligne.world.ChunkPos;
import fr.survieenligne.world.World;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Orchestrateur principal du serveur Minecraft « Survie en ligne » :
 * boucle de jeu à 20 TPS, gestion des joueurs, synchronisation multijoueur,
 * persistance du monde, console interactive et dashboard web intégré.
 */
public final class MinecraftServer {

    private static final long TICK_INTERVAL_NANOS = 50_000_000L; // 50 ms = 20 TPS

    private final ServerConfig config;
    private final ServerLogger logger;
    private final ServerMetrics metrics = new ServerMetrics();
    private final World world;
    private final NetworkServer networkServer;
    private final CommandManager commandManager;
    private final WebDashboardServer webDashboard;

    private final Map<UUID, Player> players = new ConcurrentHashMap<>();
    private final AtomicInteger entityIdGenerator = new AtomicInteger(1);
    private final AtomicLong keepAliveCounter = new AtomicLong(1);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final boolean interactiveConsole;

    private Thread tickThread;
    private Thread consoleThread;

    public MinecraftServer(ServerConfig config) {
        this(config, true, true);
    }

    public MinecraftServer(ServerConfig config, boolean consoleOutput, boolean interactiveConsole) {
        this.config = config;
        this.logger = new ServerLogger(consoleOutput);
        this.interactiveConsole = interactiveConsole;
        this.world = new World(config.worldSeed(), config.worldType(), config.worldDirectory(), logger);
        this.networkServer = new NetworkServer(this, config.port());
        this.commandManager = new CommandManager(this);
        this.webDashboard = config.webDashboardEnabled()
                ? new WebDashboardServer(this, config.webDashboardPort())
                : null;
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        long startMs = System.currentTimeMillis();
        logger.info("Démarrage du serveur « Survie en ligne » (Minecraft "
                + ProtocolConstants.MINECRAFT_VERSION + " / Java " + System.getProperty("java.version") + ")...");

        // Pré-génération de la zone autour du spawn
        int pregenRadius = Math.min(3, config.viewDistance());
        world.pregenerateSpawn(pregenRadius);
        BlockPos spawn = world.getSpawnPosition();
        logger.info("Monde généré (" + world.worldType() + ", seed=" + world.seed()
                + ", " + world.loadedChunkCount() + " chunks, spawn=" + spawn.x() + "," + spawn.y() + "," + spawn.z() + ")");

        // Démarrage du serveur TCP Minecraft
        networkServer.start();
        logger.info("Serveur Minecraft à l'écoute sur le port TCP " + networkServer.boundPort());

        // Démarrage du dashboard web optionnel
        if (webDashboard != null) {
            webDashboard.start();
            logger.info("Dashboard web d'administration disponible sur http://localhost:" + webDashboard.boundPort());
        }

        // Lancement de la boucle de tick 20 TPS
        tickThread = Thread.ofPlatform().name("survie-tick-loop").start(this::tickLoop);

        // Console interactive optionnelle
        if (interactiveConsole) {
            consoleThread = Thread.ofVirtual().name("survie-console").start(this::consoleLoop);
        }

        long elapsed = System.currentTimeMillis() - startMs;
        logger.info("Serveur prêt en " + elapsed + " ms ! Tapez « help » pour la liste des commandes.");
    }

    public void requestStop() {
        stop();
    }

    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }

        logger.info("Arrêt du serveur « Survie en ligne »...");

        for (Player player : List.copyOf(players.values())) {
            player.connection().sendDisconnect("Fermeture du serveur « Survie en ligne ».");
        }
        players.clear();

        networkServer.stop();

        if (webDashboard != null) {
            webDashboard.stop();
        }

        int saved = world.saveDirtyChunks();
        logger.info("Monde sauvegardé (" + saved + " chunk(s) modifié(s) écrit(s)).");

        if (tickThread != null && tickThread != Thread.currentThread()) {
            tickThread.interrupt();
            try {
                tickThread.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        logger.info("Serveur arrêté proprement.");
    }

    public void awaitShutdown() {
        if (tickThread != null) {
            try {
                tickThread.join();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ==================== BOUCLE DE JEU (20 TPS) ====================

    private void tickLoop() {
        long tickNumber = 0;
        long autoSaveTicks = Math.max(200L, config.autoSaveIntervalSeconds() * 20L);

        while (running.get()) {
            long tickStart = System.nanoTime();
            try {
                tick(++tickNumber, autoSaveTicks);
            } catch (Exception e) {
                logger.error("Exception dans la boucle de tick", e);
            }
            long duration = System.nanoTime() - tickStart;
            metrics.recordTickDuration(duration);

            long sleepNanos = TICK_INTERVAL_NANOS - duration;
            if (sleepNanos > 0) {
                try {
                    Thread.sleep(sleepNanos / 1_000_000L, (int) (sleepNanos % 1_000_000L));
                } catch (InterruptedException e) {
                    if (!running.get()) break;
                }
            }
        }
    }

    private void tick(long tickNumber, long autoSaveTicks) {
        world.tickTime();

        // Synchronisation de l'heure chaque seconde (20 ticks)
        if (tickNumber % 20 == 0 && !players.isEmpty()) {
            broadcastTimeUpdate();
        }

        // Envoi des Keep-Alive toutes les 10 secondes (200 ticks)
        if (tickNumber % 200 == 0 && !players.isEmpty()) {
            long id = keepAliveCounter.getAndIncrement();
            for (Player player : players.values()) {
                player.connection().sendKeepAlive(id);
            }
        }

        // Sauvegarde automatique périodique
        if (tickNumber % autoSaveTicks == 0) {
            int saved = world.saveDirtyChunks();
            if (saved > 0) {
                logger.info("Sauvegarde automatique : " + saved + " chunk(s) enregistré(s).");
            }
        }
    }

    // ==================== ÉVÉNEMENTS JOUEURS ====================

    public void handlePlayerJoin(ClientConnection conn, UUID uuid, String username, int viewDistance) throws IOException {
        BlockPos spawn = world.getSpawnPosition();
        Location spawnLoc = new Location(spawn.x() + 0.5, spawn.y(), spawn.z() + 0.5, 0f, 0f, false);
        GameMode defaultMode = GameMode.fromString(config.defaultGameMode());
        if (defaultMode == null) defaultMode = GameMode.SURVIVAL;

        Player player = new Player(
                entityIdGenerator.getAndIncrement(),
                uuid,
                username,
                conn,
                spawnLoc,
                defaultMode,
                Math.min(viewDistance, config.viewDistance())
        );
        conn.setPlayer(player);
        players.put(uuid, player);

        // 1. Login (Play)
        conn.sendLoginPlay(player, hashSeed(world.seed()), config.maxPlayers(), player.viewDistance());
        conn.sendDefaultSpawn(spawn);
        conn.sendTimeUpdate(world.worldAge(), world.timeOfDay());

        // 2. Début du chargement des chunks (Game Event 13 obligatoire en 1.20.3+)
        conn.sendStartWaitingForChunks();
        streamChunksAroundPlayer(player);

        // 3. Synchronisation de la position initiale
        conn.sendTeleport(spawnLoc);

        // 4. Tab list & entités multijoueur
        conn.sendPlayerInfoAdd(players.values());
        for (Player existing : players.values()) {
            if (!existing.uuid().equals(uuid)) {
                conn.sendSpawnPlayer(existing);
                existing.connection().sendPlayerInfoAdd(List.of(player));
                existing.connection().sendSpawnPlayer(player);
            }
        }

        logger.info(username + " a rejoint « Survie en ligne » depuis " + conn.remoteAddress());
        broadcastSystemMessage("+ " + username + " a rejoint la survie !", "yellow");
        player.sendColoredMessage("Bienvenue sur Survie en ligne ! Tapez /help pour voir les commandes.", "green");
    }

    public void handleDisconnect(ClientConnection conn) {
        Player player = conn.player();
        if (player == null) {
            return;
        }
        if (players.remove(player.uuid()) != null) {
            for (Player other : players.values()) {
                other.connection().sendRemoveEntity(player.entityId());
                other.connection().sendPlayerInfoRemove(player.uuid());
            }
            logger.info(player.name() + " s'est déconnecté.");
            broadcastSystemMessage("- " + player.name() + " a quitté la survie.", "gray");
        }
    }

    public void handlePlayerChat(Player sender, String message) {
        String clean = message.trim();
        if (clean.isEmpty()) return;
        if (clean.startsWith("/")) {
            commandManager.execute(sender, clean);
            return;
        }
        String formatted = "<" + sender.name() + "> " + clean;
        logger.chat(formatted);
        broadcastSystemMessage(formatted, "white");
    }

    public void handlePlayerMove(Player player, Location newLoc) {
        Location previous = player.location();
        player.setLocation(newLoc);

        if (previous.distanceSquared(newLoc) > 0.0001 || previous.yaw() != newLoc.yaw() || previous.pitch() != newLoc.pitch()) {
            for (Player other : players.values()) {
                if (!other.uuid().equals(player.uuid())) {
                    other.connection().sendEntityTeleport(player);
                }
            }
        }

        ChunkPos newCenter = newLoc.chunkPos();
        if (!newCenter.equals(player.centerChunk())) {
            player.setCenterChunk(newCenter);
            streamChunksAroundPlayer(player);
        }
    }

    public void handleBlockBreak(Player player, BlockPos pos) {
        if (pos.y() <= 0) {
            // Annule la destruction de la bedrock côté client
            player.connection().sendBlockUpdate(pos, BlockState.BEDROCK);
            return;
        }
        world.setBlock(pos, BlockState.AIR);
        broadcastBlockUpdate(pos, BlockState.AIR);
    }

    public void handleBlockPlace(Player player, BlockPos pos) {
        if (pos.y() <= 0 || pos.y() > Chunk.MAX_Y) {
            return;
        }
        int placedState = BlockState.COBBLESTONE;
        world.setBlock(pos, placedState);
        broadcastBlockUpdate(pos, placedState);
    }

    public void teleportPlayer(Player player, Location dest) {
        player.setLocation(dest);
        player.setCenterChunk(dest.chunkPos());
        streamChunksAroundPlayer(player);
        player.connection().sendTeleport(dest);
        for (Player other : players.values()) {
            if (!other.uuid().equals(player.uuid())) {
                other.connection().sendEntityTeleport(player);
            }
        }
    }

    public void setPlayerGameMode(Player player, GameMode mode) {
        player.setGameMode(mode);
        player.connection().sendGameModeChange(mode);
        for (Player other : players.values()) {
            other.connection().sendPlayerInfoAdd(List.of(player));
        }
        player.sendColoredMessage("Votre mode de jeu est désormais : " + mode.frenchLabel(), "aqua");
    }

    private void streamChunksAroundPlayer(Player player) {
        ChunkPos center = player.centerChunk();
        int radius = player.viewDistance();
        player.connection().sendCenterChunk(center.x(), center.z());

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                ChunkPos cp = new ChunkPos(center.x() + dx, center.z() + dz);
                if (player.loadedChunks().add(cp)) {
                    Chunk chunk = world.getOrCreateChunk(cp);
                    player.connection().sendChunk(chunk);
                }
            }
        }
    }

    // ==================== DIFFUSION & UTILITAIRES ====================

    public void broadcastSystemMessage(String text, String color) {
        for (Player player : players.values()) {
            player.connection().sendSystemChat(text, color);
        }
    }

    public void broadcastBlockUpdate(BlockPos pos, int blockStateId) {
        for (Player player : players.values()) {
            player.connection().sendBlockUpdate(pos, blockStateId);
        }
    }

    public void broadcastTimeUpdate() {
        long age = world.worldAge();
        long tod = world.timeOfDay();
        for (Player player : players.values()) {
            player.connection().sendTimeUpdate(age, tod);
        }
    }

    public String buildStatusJson() {
        StringBuilder sample = new StringBuilder("[");
        int count = 0;
        for (Player p : players.values()) {
            if (count > 0) sample.append(',');
            sample.append("{\"name\":").append(JsonUtil.quote(p.name()))
                    .append(",\"id\":").append(JsonUtil.quote(p.uuid().toString())).append('}');
            if (++count >= 12) break;
        }
        sample.append(']');

        return "{"
                + "\"version\":{\"name\":" + JsonUtil.quote(ProtocolConstants.MINECRAFT_VERSION)
                + ",\"protocol\":" + ProtocolConstants.PROTOCOL_VERSION + "},"
                + "\"players\":{\"max\":" + config.maxPlayers()
                + ",\"online\":" + players.size()
                + ",\"sample\":" + sample + "},"
                + "\"description\":{\"text\":" + JsonUtil.quote(config.motd()) + "},"
                + "\"enforcesSecureChat\":false,"
                + "\"previewsChat\":false"
                + "}";
    }

    private void consoleLoop() {
        CommandSender consoleSender = new CommandSender() {
            @Override
            public String name() { return "Console"; }

            @Override
            public void sendMessage(String message) { logger.info(message); }
        };

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            while (running.get()) {
                String line = reader.readLine();
                if (line == null) {
                    break;
                }
                commandManager.execute(consoleSender, line);
            }
        } catch (IOException ignored) {}
    }

    private static long hashSeed(long seed) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = new byte[8];
            for (int i = 7; i >= 0; i--) {
                bytes[i] = (byte) (seed & 0xFF);
                seed >>= 8;
            }
            byte[] hash = md.digest(bytes);
            long result = 0;
            for (int i = 0; i < 8; i++) {
                result = (result << 8) | (hash[i] & 0xFFL);
            }
            return result;
        } catch (Exception e) {
            return seed;
        }
    }

    // ==================== ACCESSEURS ====================

    public boolean isRunning() { return running.get(); }
    public ServerConfig config() { return config; }
    public ServerLogger logger() { return logger; }
    public ServerMetrics metrics() { return metrics; }
    public World world() { return world; }
    public CommandManager commandManager() { return commandManager; }
    public int minecraftPort() { return networkServer.boundPort(); }
    public int webPort() { return webDashboard != null ? webDashboard.boundPort() : -1; }

    public Collection<Player> onlinePlayers() {
        return Collections.unmodifiableCollection(players.values());
    }

    public Player findPlayer(String name) {
        if (name == null) return null;
        for (Player p : players.values()) {
            if (p.name().equalsIgnoreCase(name)) {
                return p;
            }
        }
        return null;
    }
}
