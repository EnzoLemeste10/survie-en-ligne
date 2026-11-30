package fr.survieenligne.entity;

/**
 * Modes de jeu Minecraft pris en charge par le serveur.
 */
public enum GameMode {
    SURVIVAL(0, "Survie"),
    CREATIVE(1, "Créatif"),
    ADVENTURE(2, "Aventure"),
    SPECTATOR(3, "Spectateur");

    private final int id;
    private final String frenchLabel;

    GameMode(int id, String frenchLabel) {
        this.id = id;
        this.frenchLabel = frenchLabel;
    }

    public int id() {
        return id;
    }

    public String frenchLabel() {
        return frenchLabel;
    }

    public static GameMode fromString(String input) {
        if (input == null) return SURVIVAL;
        return switch (input.trim().toLowerCase()) {
            case "0", "s", "survival", "survie" -> SURVIVAL;
            case "1", "c", "creative", "creatif", "créatif" -> CREATIVE;
            case "2", "a", "adventure", "aventure" -> ADVENTURE;
            case "3", "sp", "spectator", "spectateur" -> SPECTATOR;
            default -> null;
        };
    }
}
