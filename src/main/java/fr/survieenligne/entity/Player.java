package fr.survieenligne.entity;

import fr.survieenligne.command.CommandSender;
import fr.survieenligne.network.ClientConnection;
import fr.survieenligne.world.ChunkPos;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Représente un joueur connecté en jeu sur le serveur « Survie en ligne ».
 */
public final class Player implements CommandSender {

    private final int entityId;
    private final UUID uuid;
    private final String username;
    private final ClientConnection connection;
    private final Instant joinedAt;
    private final Set<ChunkPos> loadedChunks = ConcurrentHashMap.newKeySet();

    private volatile Location location;
    private volatile GameMode gameMode;
    private volatile int pingMs;
    private volatile int viewDistance;
    private volatile ChunkPos centerChunk;

    public Player(
            int entityId,
            UUID uuid,
            String username,
            ClientConnection connection,
            Location spawnLocation,
            GameMode gameMode,
            int viewDistance
    ) {
        this.entityId = entityId;
        this.uuid = uuid;
        this.username = username;
        this.connection = connection;
        this.joinedAt = Instant.now();
        this.location = spawnLocation;
        this.gameMode = gameMode;
        this.viewDistance = viewDistance;
        this.centerChunk = spawnLocation.chunkPos();
    }

    public int entityId() {
        return entityId;
    }

    public UUID uuid() {
        return uuid;
    }

    @Override
    public String name() {
        return username;
    }

    public ClientConnection connection() {
        return connection;
    }

    public Instant joinedAt() {
        return joinedAt;
    }

    public Location location() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }

    public GameMode gameMode() {
        return gameMode;
    }

    public void setGameMode(GameMode gameMode) {
        this.gameMode = gameMode;
    }

    public int pingMs() {
        return pingMs;
    }

    public void setPingMs(int pingMs) {
        this.pingMs = Math.max(0, pingMs);
    }

    public int viewDistance() {
        return viewDistance;
    }

    public void setViewDistance(int viewDistance) {
        this.viewDistance = Math.max(2, Math.min(12, viewDistance));
    }

    public ChunkPos centerChunk() {
        return centerChunk;
    }

    public void setCenterChunk(ChunkPos centerChunk) {
        this.centerChunk = centerChunk;
    }

    public Set<ChunkPos> loadedChunks() {
        return loadedChunks;
    }

    @Override
    public void sendMessage(String message) {
        connection.sendSystemChat(message, "white");
    }

    public void sendColoredMessage(String message, String color) {
        connection.sendSystemChat(message, color);
    }
}
