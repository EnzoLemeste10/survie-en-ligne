package fr.survieenligne.command;

import fr.survieenligne.entity.GameMode;
import fr.survieenligne.entity.Location;
import fr.survieenligne.entity.Player;
import fr.survieenligne.server.MinecraftServer;
import fr.survieenligne.world.BlockPos;

import java.util.Collection;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Registre et parseur de commandes utilisables en jeu (chat), dans la console serveur
 * ou depuis le terminal du dashboard web.
 */
public final class CommandManager {

    private final MinecraftServer server;

    public CommandManager(MinecraftServer server) {
        this.server = server;
    }

    public void execute(CommandSender sender, String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            return;
        }
        String trimmed = rawInput.trim();
        if (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return;
        }

        String[] parts = trimmed.split("\\s+");
        String label = parts[0].toLowerCase(Locale.ROOT);
        String[] args = new String[parts.length - 1];
        System.arraycopy(parts, 1, args, 0, args.length);

        switch (label) {
            case "help", "?" -> handleHelp(sender);
            case "list", "players" -> handleList(sender);
            case "say" -> handleSay(sender, args);
            case "tps", "stats" -> handleTps(sender);
            case "seed" -> sender.sendMessage("Graine du monde : " + server.world().seed()
                    + " (type : " + server.world().worldType() + ")");
            case "time" -> handleTime(sender, args);
            case "gamemode", "gm" -> handleGameMode(sender, args);
            case "tp", "teleport" -> handleTeleport(sender, args);
            case "spawn" -> handleSpawn(sender);
            case "save" -> handleSave(sender);
            case "kick" -> handleKick(sender, args);
            case "stop", "shutdown" -> {
                sender.sendMessage("Arrêt du serveur « Survie en ligne » en cours...");
                server.requestStop();
            }
            default -> sender.sendMessage("Commande inconnue : /" + label + " (tapez /help pour la liste)");
        }
    }

    private void handleHelp(CommandSender sender) {
        sender.sendMessage("=== Commandes Survie en ligne ===");
        sender.sendMessage("/help — Affiche cette aide");
        sender.sendMessage("/list — Liste les joueurs en ligne");
        sender.sendMessage("/say <message> — Diffuse une annonce serveur");
        sender.sendMessage("/tp [joueur] <x> <y> <z> — Téléporte un joueur");
        sender.sendMessage("/spawn — Téléporte au point d'apparition");
        sender.sendMessage("/gamemode <survival|creative|adventure|spectator> [joueur]");
        sender.sendMessage("/time <day|noon|sunset|night|set <ticks>> — Modifie l'heure du monde");
        sender.sendMessage("/tps — Affiche TPS, MSPT et mémoire JVM");
        sender.sendMessage("/seed — Affiche la graine du monde");
        sender.sendMessage("/save — Sauvegarde les chunks modifiés sur disque");
        sender.sendMessage("/kick <joueur> [raison] — Expulse un joueur");
        sender.sendMessage("/stop — Arrête proprement le serveur");
    }

    private void handleList(CommandSender sender) {
        Collection<Player> players = server.onlinePlayers();
        if (players.isEmpty()) {
            sender.sendMessage("Aucun joueur connecté (0/" + server.config().maxPlayers() + ").");
            return;
        }
        String names = players.stream()
                .map(p -> p.name() + " (" + p.pingMs() + " ms)")
                .collect(Collectors.joining(", "));
        sender.sendMessage("Joueurs en ligne (" + players.size() + "/" + server.config().maxPlayers() + ") : " + names);
    }

    private void handleSay(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("Usage : /say <message>");
            return;
        }
        String message = String.join(" ", args);
        server.broadcastSystemMessage("[Serveur] " + message, "light_purple");
        sender.sendMessage("Annonce diffusée : " + message);
    }

    private void handleTps(CommandSender sender) {
        var m = server.metrics();
        String msg = String.format(
                Locale.US,
                "TPS : %.2f / 20.00 | MSPT : %.2f ms | Mémoire : %d / %d Mo | Chunks : %d | Joueurs : %d",
                m.currentTps(), m.averageMspt(), m.usedMemoryMb(), m.maxMemoryMb(),
                server.world().loadedChunkCount(), server.onlinePlayers().size()
        );
        sender.sendMessage(msg);
    }

    private void handleTime(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("Heure actuelle du monde : " + server.world().timeOfDay() + " ticks");
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        Long targetTime = switch (sub) {
            case "day", "jour" -> 1000L;
            case "noon", "midi" -> 6000L;
            case "sunset", "soir" -> 12500L;
            case "night", "nuit" -> 13000L;
            case "midnight", "minuit" -> 18000L;
            case "set" -> {
                if (args.length < 2) yield null;
                yield switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "day", "jour" -> 1000L;
                    case "noon", "midi" -> 6000L;
                    case "night", "nuit" -> 13000L;
                    default -> parseLongOrNull(args[1]);
                };
            }
            default -> parseLongOrNull(sub);
        };

        if (targetTime == null) {
            sender.sendMessage("Usage : /time <day|noon|sunset|night|set <ticks>>");
            return;
        }
        server.world().setTimeOfDay(targetTime);
        server.broadcastTimeUpdate();
        sender.sendMessage("Heure du monde définie à " + server.world().timeOfDay() + " ticks.");
    }

    private void handleGameMode(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("Usage : /gamemode <survival|creative|adventure|spectator> [joueur]");
            return;
        }
        GameMode mode = GameMode.fromString(args[0]);
        if (mode == null) {
            sender.sendMessage("Mode de jeu invalide : " + args[0]);
            return;
        }
        Player target;
        if (args.length >= 2) {
            target = server.findPlayer(args[1]);
            if (target == null) {
                sender.sendMessage("Joueur introuvable : " + args[1]);
                return;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage("Précisez un joueur depuis la console : /gamemode " + args[0] + " <joueur>");
            return;
        }
        server.setPlayerGameMode(target, mode);
        sender.sendMessage("Mode de jeu de " + target.name() + " changé en " + mode.frenchLabel() + ".");
    }

    private void handleTeleport(CommandSender sender, String[] args) {
        Player target;
        int coordOffset;
        if (args.length == 3 && sender instanceof Player p) {
            target = p;
            coordOffset = 0;
        } else if (args.length == 4) {
            target = server.findPlayer(args[0]);
            if (target == null) {
                sender.sendMessage("Joueur introuvable : " + args[0]);
                return;
            }
            coordOffset = 1;
        } else {
            sender.sendMessage("Usage : /tp [joueur] <x> <y> <z>");
            return;
        }

        try {
            double x = Double.parseDouble(args[coordOffset]);
            double y = Double.parseDouble(args[coordOffset + 1]);
            double z = Double.parseDouble(args[coordOffset + 2]);
            Location dest = new Location(x, y, z, target.location().yaw(), target.location().pitch(), false);
            server.teleportPlayer(target, dest);
            sender.sendMessage(String.format(Locale.US, "%s téléporté vers (%.1f, %.1f, %.1f).", target.name(), x, y, z));
        } catch (NumberFormatException e) {
            sender.sendMessage("Coordonnées invalides.");
        }
    }

    private void handleSpawn(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            BlockPos sp = server.world().getSpawnPosition();
            sender.sendMessage("Point d'apparition du monde : " + sp.x() + ", " + sp.y() + ", " + sp.z());
            return;
        }
        BlockPos sp = server.world().getSpawnPosition();
        server.teleportPlayer(p, new Location(sp.x() + 0.5, sp.y(), sp.z() + 0.5, 0f, 0f, false));
        p.sendColoredMessage("Téléporté au point d'apparition !", "green");
    }

    private void handleSave(CommandSender sender) {
        int saved = server.world().saveDirtyChunks();
        sender.sendMessage("Sauvegarde terminée (" + saved + " chunk(s) modifié(s) enregistré(s)).");
    }

    private void handleKick(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("Usage : /kick <joueur> [raison]");
            return;
        }
        Player target = server.findPlayer(args[0]);
        if (target == null) {
            sender.sendMessage("Joueur introuvable : " + args[0]);
            return;
        }
        String reason = args.length > 1
                ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length))
                : "Expulsé par un administrateur";
        target.connection().sendDisconnect(reason);
        sender.sendMessage("Joueur " + target.name() + " expulsé (" + reason + ").");
    }

    private static Long parseLongOrNull(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
