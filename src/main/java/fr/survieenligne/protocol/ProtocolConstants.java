package fr.survieenligne.protocol;

/**
 * Constantes du protocole réseau Minecraft Java Edition 1.20.4 (Protocole 765).
 */
public final class ProtocolConstants {

    public static final String MINECRAFT_VERSION = "1.20.4";
    public static final int PROTOCOL_VERSION = 765;
    public static final String SERVER_BRAND = "Survie en ligne";

    private ProtocolConstants() {}

    public enum ConnectionState {
        HANDSHAKING,
        STATUS,
        LOGIN,
        CONFIGURATION,
        PLAY
    }

    // --- HANDSHAKING ---
    public static final int C2S_HANDSHAKE = 0x00;

    // --- STATUS ---
    public static final int C2S_STATUS_REQUEST = 0x00;
    public static final int C2S_PING_REQUEST = 0x01;
    public static final int S2C_STATUS_RESPONSE = 0x00;
    public static final int S2C_PING_RESPONSE = 0x01;

    // --- LOGIN ---
    public static final int C2S_LOGIN_START = 0x00;
    public static final int C2S_LOGIN_ACKNOWLEDGED = 0x03;
    public static final int S2C_LOGIN_DISCONNECT = 0x00;
    public static final int S2C_LOGIN_SUCCESS = 0x02;
    public static final int S2C_SET_COMPRESSION = 0x03;

    // --- CONFIGURATION ---
    public static final int C2S_CONFIG_CLIENT_INFO = 0x00;
    public static final int C2S_CONFIG_PLUGIN_MESSAGE = 0x01;
    public static final int C2S_CONFIG_FINISH_ACK = 0x02;
    public static final int C2S_CONFIG_KEEP_ALIVE = 0x03;
    public static final int S2C_CONFIG_PLUGIN_MESSAGE = 0x00;
    public static final int S2C_CONFIG_DISCONNECT = 0x01;
    public static final int S2C_CONFIG_FINISH = 0x02;
    public static final int S2C_CONFIG_KEEP_ALIVE = 0x03;
    public static final int S2C_CONFIG_REGISTRY_DATA = 0x05;

    // --- PLAY (Client -> Serveur) ---
    public static final int C2S_PLAY_CONFIRM_TELEPORT = 0x00;
    public static final int C2S_PLAY_CHAT_COMMAND = 0x04;
    public static final int C2S_PLAY_CHAT_MESSAGE = 0x05;
    public static final int C2S_PLAY_CLIENT_INFO = 0x09;
    public static final int C2S_PLAY_KEEP_ALIVE = 0x15;
    public static final int C2S_PLAY_SET_POSITION = 0x17;
    public static final int C2S_PLAY_SET_POSITION_ROTATION = 0x18;
    public static final int C2S_PLAY_SET_ROTATION = 0x19;
    public static final int C2S_PLAY_SET_ON_GROUND = 0x1A;
    public static final int C2S_PLAY_PLAYER_ACTION = 0x21;
    public static final int C2S_PLAY_USE_ITEM_ON = 0x35;

    // --- PLAY (Serveur -> Client) ---
    public static final int S2C_PLAY_SPAWN_ENTITY = 0x01;
    public static final int S2C_PLAY_BLOCK_UPDATE = 0x09;
    public static final int S2C_PLAY_DISCONNECT = 0x1B;
    public static final int S2C_PLAY_GAME_EVENT = 0x20;
    public static final int S2C_PLAY_KEEP_ALIVE = 0x24;
    public static final int S2C_PLAY_CHUNK_DATA_LIGHT = 0x25;
    public static final int S2C_PLAY_LOGIN = 0x29;
    public static final int S2C_PLAY_UPDATE_ENTITY_POS = 0x2C;
    public static final int S2C_PLAY_UPDATE_ENTITY_POS_ROT = 0x2D;
    public static final int S2C_PLAY_UPDATE_ENTITY_ROT = 0x2E;
    public static final int S2C_PLAY_PLAYER_INFO_REMOVE = 0x3B;
    public static final int S2C_PLAY_PLAYER_INFO_UPDATE = 0x3C;
    public static final int S2C_PLAY_SYNC_PLAYER_POS = 0x3E;
    public static final int S2C_PLAY_REMOVE_ENTITIES = 0x40;
    public static final int S2C_PLAY_SET_HEAD_ROTATION = 0x46;
    public static final int S2C_PLAY_SET_CENTER_CHUNK = 0x52;
    public static final int S2C_PLAY_SET_DEFAULT_SPAWN = 0x54;
    public static final int S2C_PLAY_UPDATE_TIME = 0x62;
    public static final int S2C_PLAY_SYSTEM_CHAT = 0x69;
    public static final int S2C_PLAY_TELEPORT_ENTITY = 0x6D;

    // Type d'entité minecraft:player dans le registre 1.20.4
    public static final int ENTITY_TYPE_PLAYER = 122;
}
