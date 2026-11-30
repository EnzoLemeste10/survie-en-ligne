package fr.survieenligne.command;

/**
 * Émetteur d'une commande serveur (joueur en jeu, console locale ou dashboard web).
 */
public interface CommandSender {

    String name();

    void sendMessage(String message);
}
