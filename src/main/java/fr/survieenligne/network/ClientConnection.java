package fr.survieenligne.network;

import fr.survieenligne.entity.GameMode;
import fr.survieenligne.entity.Location;
import fr.survieenligne.entity.Player;
import fr.survieenligne.protocol.ProtocolConstants;
import fr.survieenligne.protocol.ProtocolConstants.ConnectionState;
import fr.survieenligne.protocol.RegistryDataBuilder;
import fr.survieenligne.protocol.codec.PacketBuffer;
import fr.survieenligne.protocol.codec.PacketFramer;
import fr.survieenligne.protocol.nbt.NbtIO;
import fr.survieenligne.server.MinecraftServer;
import fr.survieenligne.web.JsonUtil;
import fr.survieenligne.world.BlockPos;
import fr.survieenligne.world.Chunk;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gère une connexion TCP individuelle d'un client Minecraft sur un Virtual Thread Java 21.
 * Implémente la machine à états complète 1.20.4 :
 * {@code HANDSHAKING -> STATUS | (LOGIN -> CONFIGURATION -> PLAY)}.
 */
public final class ClientConnection implements Runnable {

    private final Socket socket;
    private final MinecraftServer server;
    private final InputStream in;
    private final OutputStream out;
    private final Object writeLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicInteger teleportCounter = new AtomicInteger(1);

    private volatile ConnectionState state = ConnectionState.HANDSHAKING;
    private volatile int compressionThreshold = -1;
    private volatile String pendingUsername;
    private volatile UUID pendingUuid;
    private volatile int clientViewDistance;
    private volatile Player player;

    private volatile long pendingKeepAliveId = -1;
    private volatile long lastKeepAliveSentMs = 0;

    public ClientConnection(Socket socket, MinecraftServer server) throws IOException {
        this.socket = socket;
        this.socket.setTcpNoDelay(true);
        this.socket.setSoTimeout(30_000);
        this.server = server;
        this.in = new BufferedInputStream(socket.getInputStream());
        this.out = new BufferedOutputStream(socket.getOutputStream());
        this.clientViewDistance = server.config().viewDistance();
    }

    public ConnectionState state() {
        return state;
    }

    public Player player() {
        return player;
    }

    public void setPlayer(Player player) {
        this.player = player;
    }

    public String remoteAddress() {
        return socket.getRemoteSocketAddress() != null ? socket.getRemoteSocketAddress().toString() : "inconnu";
    }

    @Override
    public void run() {
        try {
            while (!closed.get() && server.isRunning()) {
                PacketFramer.RawPacket raw = PacketFramer.readPacket(in, compressionThreshold);
                server.metrics().recordPacketIn();
                handlePacket(raw.packetId(), new PacketBuffer(raw.payload()));
            }
        } catch (EOFException | SocketException ignored) {
            // Déconnexion normale du client
        } catch (IOException e) {
            if (!closed.get() && server.isRunning()) {
                server.logger().warn("Erreur réseau avec " + displayName() + " : " + e.getMessage());
            }
        } finally {
            close();
        }
    }

    private void handlePacket(int packetId, PacketBuffer buf) throws IOException {
        switch (state) {
            case HANDSHAKING -> handleHandshake(packetId, buf);
            case STATUS -> handleStatus(packetId, buf);
            case LOGIN -> handleLogin(packetId, buf);
            case CONFIGURATION -> handleConfiguration(packetId, buf);
            case PLAY -> handlePlay(packetId, buf);
        }
    }

    // ==================== HANDSHAKING ====================

    private void handleHandshake(int packetId, PacketBuffer buf) throws IOException {
        if (packetId != ProtocolConstants.C2S_HANDSHAKE) {
            close();
            return;
        }
        int protocolVersion = buf.readVarInt();
        buf.readString(255); // serverAddress
        buf.readUnsignedShort(); // serverPort
        int nextState = buf.readVarInt();

        if (nextState == 1) {
            state = ConnectionState.STATUS;
        } else if (nextState == 2) {
            state = ConnectionState.LOGIN;
            if (protocolVersion != ProtocolConstants.PROTOCOL_VERSION) {
                sendDisconnect("Version incompatible ! Connectez-vous en Minecraft "
                        + ProtocolConstants.MINECRAFT_VERSION + " (protocole " + ProtocolConstants.PROTOCOL_VERSION + ").");
            }
        } else {
            close();
        }
    }

    // ==================== STATUS (Server List Ping) ====================

    private void handleStatus(int packetId, PacketBuffer buf) throws IOException {
        if (packetId == ProtocolConstants.C2S_STATUS_REQUEST) {
            String statusJson = server.buildStatusJson();
            PacketBuffer resp = new PacketBuffer().writeString(statusJson);
            sendPacket(ProtocolConstants.S2C_STATUS_RESPONSE, resp.toByteArray());
        } else if (packetId == ProtocolConstants.C2S_PING_REQUEST) {
            long payload = buf.readLong();
            PacketBuffer resp = new PacketBuffer().writeLong(payload);
            sendPacket(ProtocolConstants.S2C_PING_RESPONSE, resp.toByteArray());
            close();
        }
    }

    // ==================== LOGIN ====================

    private void handleLogin(int packetId, PacketBuffer buf) throws IOException {
        if (packetId == ProtocolConstants.C2S_LOGIN_START) {
            String username = buf.readString(16);
            if (buf.readableBytes() >= 16) {
                buf.readUuid(); // UUID client ignoré en mode hors-ligne
            }

            if (server.onlinePlayers().size() >= server.config().maxPlayers()) {
                sendDisconnect("Le serveur « Survie en ligne » est complet !");
                return;
            }
            if (server.findPlayer(username) != null) {
                sendDisconnect("Un joueur nommé « " + username + " » est déjà connecté.");
                return;
            }

            this.pendingUsername = username;
            this.pendingUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));

            // Activation optionnelle de la compression Zlib
            int threshold = server.config().compressionThreshold();
            if (threshold >= 0) {
                PacketBuffer compBuf = new PacketBuffer().writeVarInt(threshold);
                sendPacket(ProtocolConstants.S2C_SET_COMPRESSION, compBuf.toByteArray());
                this.compressionThreshold = threshold;
            }

            PacketBuffer success = new PacketBuffer()
                    .writeUuid(pendingUuid)
                    .writeString(pendingUsername)
                    .writeVarInt(0); // 0 properties
            sendPacket(ProtocolConstants.S2C_LOGIN_SUCCESS, success.toByteArray());

        } else if (packetId == ProtocolConstants.C2S_LOGIN_ACKNOWLEDGED) {
            state = ConnectionState.CONFIGURATION;
            sendConfigurationSequence();
        }
    }

    // ==================== CONFIGURATION ====================

    private void sendConfigurationSequence() throws IOException {
        // 1. Marque du serveur (minecraft:brand)
        PacketBuffer brandPayload = new PacketBuffer().writeString(ProtocolConstants.SERVER_BRAND);
        PacketBuffer pluginMsg = new PacketBuffer()
                .writeString("minecraft:brand")
                .writeBytes(brandPayload.toByteArray());
        sendPacket(ProtocolConstants.S2C_CONFIG_PLUGIN_MESSAGE, pluginMsg.toByteArray());

        // 2. Registres NBT (dimensions, biomes, chat_type, damage_type)
        PacketBuffer registryPacket = new PacketBuffer()
                .writeNetworkNbt(RegistryDataBuilder.getRegistryCodec());
        sendPacket(ProtocolConstants.S2C_CONFIG_REGISTRY_DATA, registryPacket.toByteArray());

        // 3. Fin de configuration
        sendPacket(ProtocolConstants.S2C_CONFIG_FINISH, new byte[0]);
    }

    private void handleConfiguration(int packetId, PacketBuffer buf) throws IOException {
        switch (packetId) {
            case ProtocolConstants.C2S_CONFIG_CLIENT_INFO -> {
                buf.readString(16); // locale
                int viewDist = buf.readByte();
                this.clientViewDistance = Math.max(2, Math.min(server.config().viewDistance(), viewDist));
            }
            case ProtocolConstants.C2S_CONFIG_FINISH_ACK -> {
                state = ConnectionState.PLAY;
                server.handlePlayerJoin(this, pendingUuid, pendingUsername, clientViewDistance);
            }
            case ProtocolConstants.C2S_CONFIG_PLUGIN_MESSAGE, ProtocolConstants.C2S_CONFIG_KEEP_ALIVE -> {
                // Acquitté sans action supplémentaire
            }
            default -> { /* Ignoré */ }
        }
    }

    // ==================== PLAY ====================

    private void handlePlay(int packetId, PacketBuffer buf) throws IOException {
        Player p = this.player;
        if (p == null) {
            return;
        }
        switch (packetId) {
            case ProtocolConstants.C2S_PLAY_KEEP_ALIVE -> {
                long id = buf.readLong();
                if (id == pendingKeepAliveId && lastKeepAliveSentMs > 0) {
                    int rtt = (int) (System.currentTimeMillis() - lastKeepAliveSentMs);
                    p.setPingMs(rtt);
                    pendingKeepAliveId = -1;
                }
            }
            case ProtocolConstants.C2S_PLAY_CHAT_MESSAGE -> {
                String message = buf.readString(256);
                server.handlePlayerChat(p, message);
            }
            case ProtocolConstants.C2S_PLAY_CHAT_COMMAND -> {
                String command = buf.readString(256);
                server.commandManager().execute(p, command);
            }
            case ProtocolConstants.C2S_PLAY_SET_POSITION -> {
                double x = buf.readDouble();
                double y = buf.readDouble();
                double z = buf.readDouble();
                boolean onGround = buf.readBoolean();
                Location cur = p.location();
                server.handlePlayerMove(p, new Location(x, y, z, cur.yaw(), cur.pitch(), onGround));
            }
            case ProtocolConstants.C2S_PLAY_SET_POSITION_ROTATION -> {
                double x = buf.readDouble();
                double y = buf.readDouble();
                double z = buf.readDouble();
                float yaw = buf.readFloat();
                float pitch = buf.readFloat();
                boolean onGround = buf.readBoolean();
                server.handlePlayerMove(p, new Location(x, y, z, yaw, pitch, onGround));
            }
            case ProtocolConstants.C2S_PLAY_SET_ROTATION -> {
                float yaw = buf.readFloat();
                float pitch = buf.readFloat();
                boolean onGround = buf.readBoolean();
                Location cur = p.location();
                server.handlePlayerMove(p, new Location(cur.x(), cur.y(), cur.z(), yaw, pitch, onGround));
            }
            case ProtocolConstants.C2S_PLAY_SET_ON_GROUND -> {
                boolean onGround = buf.readBoolean();
                Location cur = p.location();
                p.setLocation(new Location(cur.x(), cur.y(), cur.z(), cur.yaw(), cur.pitch(), onGround));
            }
            case ProtocolConstants.C2S_PLAY_PLAYER_ACTION -> {
                int status = buf.readVarInt();
                BlockPos pos = buf.readPosition();
                buf.readByte(); // face
                // Status 0 (début en créatif) ou 2 (fin de minage en survie)
                if (status == 2 || (status == 0 && p.gameMode() == GameMode.CREATIVE)) {
                    server.handleBlockBreak(p, pos);
                }
            }
            case ProtocolConstants.C2S_PLAY_USE_ITEM_ON -> {
                buf.readVarInt(); // hand
                BlockPos clicked = buf.readPosition();
                int face = buf.readVarInt();
                BlockPos target = clicked.offsetFace(face);
                server.handleBlockPlace(p, target);
            }
            case ProtocolConstants.C2S_PLAY_CLIENT_INFO -> {
                buf.readString(16);
                int vd = buf.readByte();
                p.setViewDistance(Math.min(server.config().viewDistance(), vd));
            }
            case ProtocolConstants.C2S_PLAY_CONFIRM_TELEPORT -> buf.readVarInt();
            default -> { /* Autres paquets optionnels ignorés */ }
        }
    }

    // ==================== ENVOI DE PAQUETS S2C ====================

    public void sendPacket(int packetId, byte[] payload) {
        if (closed.get()) {
            return;
        }
        synchronized (writeLock) {
            if (closed.get()) return;
            try {
                PacketFramer.writePacket(out, packetId, payload, compressionThreshold);
                server.metrics().recordPacketOut();
            } catch (IOException e) {
                close();
            }
        }
    }

    public void sendLoginPlay(Player p, long hashedSeed, int maxPlayers, int viewDistance) throws IOException {
        PacketBuffer buf = new PacketBuffer()
                .writeInt(p.entityId())
                .writeBoolean(false) // isHardcore
                .writeVarInt(1)
                .writeString("minecraft:overworld")
                .writeVarInt(maxPlayers)
                .writeVarInt(viewDistance)
                .writeVarInt(viewDistance)
                .writeBoolean(false) // reducedDebugInfo
                .writeBoolean(true)  // enableRespawnScreen
                .writeBoolean(false) // doLimitedCrafting
                .writeString("minecraft:overworld")
                .writeString("minecraft:overworld")
                .writeLong(hashedSeed)
                .writeByte(p.gameMode().id())
                .writeByte(-1) // previousGameMode
                .writeBoolean(false) // isDebug
                .writeBoolean("FLAT".equalsIgnoreCase(server.world().worldType()))
                .writeBoolean(false) // hasDeathLocation
                .writeVarInt(0);     // portalCooldown
        sendPacket(ProtocolConstants.S2C_PLAY_LOGIN, buf.toByteArray());
    }

    public void sendStartWaitingForChunks() {
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writeByte(13) // Event 13 = Start waiting for level chunks (1.20.3+)
                    .writeFloat(0.0f);
            sendPacket(ProtocolConstants.S2C_PLAY_GAME_EVENT, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendDefaultSpawn(BlockPos spawn) {
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writePosition(spawn)
                    .writeFloat(0.0f);
            sendPacket(ProtocolConstants.S2C_PLAY_SET_DEFAULT_SPAWN, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendCenterChunk(int cx, int cz) {
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writeVarInt(cx)
                    .writeVarInt(cz);
            sendPacket(ProtocolConstants.S2C_PLAY_SET_CENTER_CHUNK, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendChunk(Chunk chunk) {
        try {
            sendPacket(ProtocolConstants.S2C_PLAY_CHUNK_DATA_LIGHT, chunk.encodePacketPayload());
        } catch (IOException e) {
            server.logger().error("Erreur d'encodage du chunk " + chunk.pos(), e);
        }
    }

    public void sendTeleport(Location loc) {
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writeDouble(loc.x())
                    .writeDouble(loc.y())
                    .writeDouble(loc.z())
                    .writeFloat(loc.yaw())
                    .writeFloat(loc.pitch())
                    .writeByte(0) // flags absolus
                    .writeVarInt(teleportCounter.getAndIncrement());
            sendPacket(ProtocolConstants.S2C_PLAY_SYNC_PLAYER_POS, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendSystemChat(String text, String color) {
        if (state != ConnectionState.PLAY) return;
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writeNetworkNbt(NbtIO.textComponent(text, color))
                    .writeBoolean(false);
            sendPacket(ProtocolConstants.S2C_PLAY_SYSTEM_CHAT, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendTimeUpdate(long worldAge, long timeOfDay) {
        if (state != ConnectionState.PLAY) return;
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writeLong(worldAge)
                    .writeLong(timeOfDay);
            sendPacket(ProtocolConstants.S2C_PLAY_UPDATE_TIME, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendBlockUpdate(BlockPos pos, int blockStateId) {
        if (state != ConnectionState.PLAY) return;
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writePosition(pos)
                    .writeVarInt(blockStateId);
            sendPacket(ProtocolConstants.S2C_PLAY_BLOCK_UPDATE, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendGameModeChange(GameMode mode) {
        if (state != ConnectionState.PLAY) return;
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writeByte(3) // Change Game Mode
                    .writeFloat(mode.id());
            sendPacket(ProtocolConstants.S2C_PLAY_GAME_EVENT, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendKeepAlive(long keepAliveId) {
        if (state != ConnectionState.PLAY) return;
        this.pendingKeepAliveId = keepAliveId;
        this.lastKeepAliveSentMs = System.currentTimeMillis();
        try {
            PacketBuffer buf = new PacketBuffer().writeLong(keepAliveId);
            sendPacket(ProtocolConstants.S2C_PLAY_KEEP_ALIVE, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendPlayerInfoAdd(Collection<Player> players) {
        if (state != ConnectionState.PLAY || players.isEmpty()) return;
        try {
            // Actions : 0x01 Add Player | 0x04 GameMode | 0x08 Listed | 0x10 Latency => 0x1D
            PacketBuffer buf = new PacketBuffer()
                    .writeByte(0x1D)
                    .writeVarInt(players.size());
            for (Player other : players) {
                buf.writeUuid(other.uuid())
                        .writeString(other.name())
                        .writeVarInt(0)
                        .writeVarInt(other.gameMode().id())
                        .writeBoolean(true)
                        .writeVarInt(other.pingMs());
            }
            sendPacket(ProtocolConstants.S2C_PLAY_PLAYER_INFO_UPDATE, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendPlayerInfoRemove(UUID uuid) {
        if (state != ConnectionState.PLAY) return;
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writeVarInt(1)
                    .writeUuid(uuid);
            sendPacket(ProtocolConstants.S2C_PLAY_PLAYER_INFO_REMOVE, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendSpawnPlayer(Player other) {
        if (state != ConnectionState.PLAY) return;
        try {
            Location loc = other.location();
            PacketBuffer buf = new PacketBuffer()
                    .writeVarInt(other.entityId())
                    .writeUuid(other.uuid())
                    .writeVarInt(ProtocolConstants.ENTITY_TYPE_PLAYER)
                    .writeDouble(loc.x())
                    .writeDouble(loc.y())
                    .writeDouble(loc.z())
                    .writeByte(loc.packedPitch())
                    .writeByte(loc.packedYaw())
                    .writeByte(loc.packedYaw())
                    .writeVarInt(0)
                    .writeShort(0)
                    .writeShort(0)
                    .writeShort(0);
            sendPacket(ProtocolConstants.S2C_PLAY_SPAWN_ENTITY, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendEntityTeleport(Player other) {
        if (state != ConnectionState.PLAY) return;
        try {
            Location loc = other.location();
            PacketBuffer tp = new PacketBuffer()
                    .writeVarInt(other.entityId())
                    .writeDouble(loc.x())
                    .writeDouble(loc.y())
                    .writeDouble(loc.z())
                    .writeByte(loc.packedYaw())
                    .writeByte(loc.packedPitch())
                    .writeBoolean(loc.onGround());
            sendPacket(ProtocolConstants.S2C_PLAY_TELEPORT_ENTITY, tp.toByteArray());

            PacketBuffer head = new PacketBuffer()
                    .writeVarInt(other.entityId())
                    .writeByte(loc.packedYaw());
            sendPacket(ProtocolConstants.S2C_PLAY_SET_HEAD_ROTATION, head.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendRemoveEntity(int entityId) {
        if (state != ConnectionState.PLAY) return;
        try {
            PacketBuffer buf = new PacketBuffer()
                    .writeVarInt(1)
                    .writeVarInt(entityId);
            sendPacket(ProtocolConstants.S2C_PLAY_REMOVE_ENTITIES, buf.toByteArray());
        } catch (IOException ignored) {}
    }

    public void sendDisconnect(String reason) {
        try {
            if (state == ConnectionState.LOGIN) {
                String json = "{\"text\":" + JsonUtil.quote(reason) + ",\"color\":\"red\"}";
                sendPacket(ProtocolConstants.S2C_LOGIN_DISCONNECT, new PacketBuffer().writeString(json).toByteArray());
            } else if (state == ConnectionState.CONFIGURATION) {
                PacketBuffer buf = new PacketBuffer().writeNetworkNbt(NbtIO.textComponent(reason, "red"));
                sendPacket(ProtocolConstants.S2C_CONFIG_DISCONNECT, buf.toByteArray());
            } else if (state == ConnectionState.PLAY) {
                PacketBuffer buf = new PacketBuffer().writeNetworkNbt(NbtIO.textComponent(reason, "red"));
                sendPacket(ProtocolConstants.S2C_PLAY_DISCONNECT, buf.toByteArray());
            }
        } catch (IOException ignored) {
        } finally {
            close();
        }
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {}
        server.handleDisconnect(this);
    }

    private String displayName() {
        if (player != null) return player.name();
        if (pendingUsername != null) return pendingUsername;
        return remoteAddress();
    }
}
