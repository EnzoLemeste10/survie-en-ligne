package fr.survieenligne.network;

import fr.survieenligne.server.MinecraftServer;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Serveur TCP acceptant les connexions Minecraft entrantes et allouant un
 * {@link Thread#ofVirtual() Virtual Thread} Java 21 par client.
 */
public final class NetworkServer {

    private final MinecraftServer server;
    private final int requestedPort;
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();

    private ServerSocket serverSocket;
    private Thread acceptThread;

    public NetworkServer(MinecraftServer server, int port) {
        this.server = server;
        this.requestedPort = port;
    }

    public void start() throws IOException {
        this.serverSocket = new ServerSocket(requestedPort);
        this.acceptThread = Thread.ofVirtual().name("mc-accept-loop").start(this::acceptLoop);
    }

    public int boundPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : requestedPort;
    }

    private void acceptLoop() {
        while (server.isRunning() && !serverSocket.isClosed()) {
            try {
                Socket clientSocket = serverSocket.accept();
                ClientConnection connection = new ClientConnection(clientSocket, server);
                virtualExecutor.submit(connection);
            } catch (SocketException e) {
                if (server.isRunning()) {
                    server.logger().warn("Socket serveur interrompu : " + e.getMessage());
                }
            } catch (IOException e) {
                if (server.isRunning()) {
                    server.logger().error("Erreur lors de l'acceptation d'un client", e);
                }
            }
        }
    }

    public void stop() {
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {}
        }
        virtualExecutor.shutdownNow();
        if (acceptThread != null) {
            acceptThread.interrupt();
        }
    }
}
