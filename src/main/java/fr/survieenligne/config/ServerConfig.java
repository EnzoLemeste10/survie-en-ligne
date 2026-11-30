package fr.survieenligne.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Configuration principale du serveur « Survie en ligne », chargée depuis {@code server.properties}.
 * Génère automatiquement un fichier par défaut s'il n'existe pas encore.
 */
public record ServerConfig(
        int port,
        String motd,
        int maxPlayers,
        int viewDistance,
        String worldType,
        long worldSeed,
        String defaultGameMode,
        boolean webDashboardEnabled,
        int webDashboardPort,
        int compressionThreshold,
        int autoSaveIntervalSeconds,
        Path worldDirectory
) {

    public static ServerConfig defaults(Path worldDirectory) {
        return new ServerConfig(
                25565,
                "§aSurvie en ligne §8| §fServeur Minecraft Java 21",
                20,
                4,
                "SURVIVAL",
                421337L,
                "SURVIVAL",
                true,
                8080,
                -1,
                120,
                worldDirectory
        );
    }

    public static ServerConfig loadOrCreate(Path propertiesFile) throws IOException {
        Path parentDir = propertiesFile.toAbsolutePath().getParent();
        Path defaultWorldDir = parentDir != null ? parentDir.resolve("world") : Path.of("world");

        Properties props = new Properties();
        if (Files.exists(propertiesFile)) {
            try (InputStream in = Files.newInputStream(propertiesFile)) {
                props.load(in);
            }
        } else {
            ServerConfig def = defaults(defaultWorldDir);
            props.setProperty("server-port", String.valueOf(def.port()));
            props.setProperty("motd", def.motd());
            props.setProperty("max-players", String.valueOf(def.maxPlayers()));
            props.setProperty("view-distance", String.valueOf(def.viewDistance()));
            props.setProperty("world-type", def.worldType());
            props.setProperty("world-seed", String.valueOf(def.worldSeed()));
            props.setProperty("gamemode", def.defaultGameMode());
            props.setProperty("web-dashboard-enabled", String.valueOf(def.webDashboardEnabled()));
            props.setProperty("web-dashboard-port", String.valueOf(def.webDashboardPort()));
            props.setProperty("network-compression-threshold", String.valueOf(def.compressionThreshold()));
            props.setProperty("autosave-interval-seconds", String.valueOf(def.autoSaveIntervalSeconds()));

            if (parentDir != null) {
                Files.createDirectories(parentDir);
            }
            try (OutputStream out = Files.newOutputStream(propertiesFile)) {
                props.store(out, "Configuration du serveur Minecraft - Survie en ligne (Java 21)");
            }
        }

        int port = parseInt(props.getProperty("server-port"), 25565);
        String motd = props.getProperty("motd", "§aSurvie en ligne §8| §fServeur Minecraft Java 21");
        int maxPlayers = Math.max(1, parseInt(props.getProperty("max-players"), 20));
        int viewDistance = Math.max(2, Math.min(12, parseInt(props.getProperty("view-distance"), 4)));
        String worldType = props.getProperty("world-type", "SURVIVAL").trim().toUpperCase();
        long worldSeed = parseLong(props.getProperty("world-seed"), 421337L);
        String gameMode = props.getProperty("gamemode", "SURVIVAL").trim().toUpperCase();
        boolean webEnabled = Boolean.parseBoolean(props.getProperty("web-dashboard-enabled", "true"));
        int webPort = parseInt(props.getProperty("web-dashboard-port"), 8080);
        int compression = parseInt(props.getProperty("network-compression-threshold"), -1);
        int autoSave = Math.max(10, parseInt(props.getProperty("autosave-interval-seconds"), 120));

        return new ServerConfig(
                port, motd, maxPlayers, viewDistance, worldType, worldSeed,
                gameMode, webEnabled, webPort, compression, autoSave, defaultWorldDir
        );
    }

    private static int parseInt(String value, int fallback) {
        if (value == null) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static long parseLong(String value, long fallback) {
        if (value == null) return fallback;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return value.trim().hashCode();
        }
    }
}
