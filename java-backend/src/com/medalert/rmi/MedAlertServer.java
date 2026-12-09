package com.medalert.rmi;

import com.medalert.ai.EdgeAIEngine;
import com.medalert.api.LocalApiServer;
import com.medalert.db.DatabaseManager;
import com.medalert.serial.SerialManager;
import com.medalert.service.ReminderScheduler;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

/**
 * MedAlert Java RMI Server & Local API Bridge Entry Point.
 * Binds strictly to localhost (127.0.0.1) and resolves RMI port conflicts automatically.
 */
public class MedAlertServer {
    public static void main(String[] args) throws Exception {
        System.setProperty("java.rmi.server.hostname", "127.0.0.1");

        int requestedRmiPort = Integer.parseInt(
                System.getProperty("medalert.rmi.port",
                        System.getenv().getOrDefault("MEDALERT_RMI_PORT", "1099")));
        int httpPort = Integer.parseInt(
                System.getProperty("medalert.http.port",
                        System.getenv().getOrDefault("MEDALERT_HTTP_PORT", "8080")));

        int rmiPort = findAvailablePort(requestedRmiPort);
        if (rmiPort != requestedRmiPort) {
            System.out.println("[WARN] Requested RMI port " + requestedRmiPort +
                    " was already in use; using available port " + rmiPort + " instead.");
        }

        DatabaseManager db = new DatabaseManager();
        SerialManager serial = new SerialManager();
        ReminderScheduler scheduler = new ReminderScheduler(db, serial);
        EdgeAIEngine ai = new EdgeAIEngine(db);

        MedAlertServiceImpl service = new MedAlertServiceImpl(db, serial, scheduler, ai, rmiPort);
        Registry registry = LocateRegistry.createRegistry(rmiPort);
        registry.rebind("MedAlertService", service);

        scheduler.start();

        Path frontendDir = Path.of("frontend").toAbsolutePath().normalize();
        LocalApiServer apiServer = new LocalApiServer(httpPort, rmiPort, frontendDir);
        apiServer.start();

        System.out.println("====================================================");
        System.out.println("MedAlert Java 21 RMI Server Started (Localhost Only)");
        System.out.println("RMI Registry   : rmi://127.0.0.1:" + rmiPort + "/MedAlertService");
        System.out.println("Local HTTP/UI  : http://127.0.0.1:" + httpPort + "/");
        System.out.println("API Auth Token : " + apiServer.getAuthToken());
        System.out.println("Database       : " + db.getConnectionNote());
        System.out.println("Detected Ports : " + serial.listAvailablePorts());
        System.out.println("====================================================");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            scheduler.shutdown();
            serial.disconnect();
            apiServer.stop();
        }));
    }

    public static int findAvailablePort(int preferredPort) throws IOException {
        for (int port = preferredPort; port < preferredPort + 20; port++) {
            try (ServerSocket socket = new ServerSocket(port)) {
                socket.setReuseAddress(true);
                return port;
            } catch (IOException ignored) {
                // Port busy, try next
            }
        }
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
