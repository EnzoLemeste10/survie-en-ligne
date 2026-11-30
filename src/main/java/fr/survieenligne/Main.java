package fr.survieenligne;

import fr.survieenligne.config.ServerConfig;
import fr.survieenligne.server.MinecraftServer;
import fr.survieenligne.tools.LoadTestClient;

import java.nio.file.Path;

/**
 * Point d'entrée principal du serveur Minecraft « Survie en ligne » (Pur Java 21).
 */
public final class Main {

    private Main() {}

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && ("--help".equalsIgnoreCase(args[0]) || "-h".equalsIgnoreCase(args[0]))) {
            printUsage();
            return;
        }

        if (args.length > 0 && "benchmark".equalsIgnoreCase(args[0])) {
            int bots = args.length > 1 ? Integer.parseInt(args[1]) : 20;
            int seconds = args.length > 2 ? Integer.parseInt(args[2]) : 4;
            LoadTestClient.runBenchmark(bots, seconds);
            return;
        }

        Path configPath = Path.of("server.properties");
        ServerConfig config = ServerConfig.loadOrCreate(configPath);
        MinecraftServer server = new MinecraftServer(config);

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop, "survie-shutdown-hook"));
        server.start();
        server.awaitShutdown();
    }

    private static void printUsage() {
        System.out.println("""
                Survie en ligne — Serveur Minecraft Java Edition 1.20.4 (Pur Java 21)
                
                Usage :
                  java -cp ... fr.survieenligne.Main                   Démarre le serveur et le dashboard web
                  java -cp ... fr.survieenligne.Main benchmark [N] [S] Lance un benchmark avec N bots pendant S secondes
                  java -cp ... fr.survieenligne.Main --help            Affiche cette aide
                """);
    }
}
