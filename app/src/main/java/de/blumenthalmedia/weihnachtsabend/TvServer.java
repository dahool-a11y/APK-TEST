package de.blumenthalmedia.weihnachtsabend;

import android.content.res.AssetManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Winziger HTTP-Server für die Fernseher-Anzeige.
 *
 * Der Fernseher öffnet http://IP-DES-HANDYS:PORT im Browser. Der Server liefert
 * dieselbe Web-App aus den Assets aus und schickt jeden Spielstand des Handys
 * per Server-Sent-Events (/events) an alle verbundenen Fernseher.
 * Er läuft nur, solange die Übertragung in der App aktiv ist.
 */
final class TvServer {

    private static final int[] PORTS = {8080, 8081, 8082, 8888, 0};

    private final AssetManager assets;
    private final List<Client> clients = new CopyOnWriteArrayList<>();
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private volatile String lastState = "null";
    private volatile ServerSocket server;
    private volatile String url = "";

    TvServer(AssetManager assets) {
        this.assets = assets;
    }

    synchronized String start() throws IOException {
        if (server != null && !server.isClosed()) return url;

        String ip = findLocalIp();
        if (ip == null) throw new IOException("Kein WLAN");

        ServerSocket socket = null;
        for (int port : PORTS) {
            try {
                socket = new ServerSocket(port);
                break;
            } catch (IOException ignored) {
                // nächsten Port versuchen
            }
        }
        if (socket == null) throw new IOException("Kein freier Port");

        server = socket;
        url = "http://" + ip + ":" + socket.getLocalPort() + "/?tv=1";
        final ServerSocket active = socket;
        pool.execute(new Runnable() {
            @Override
            public void run() {
                acceptLoop(active);
            }
        });
        pool.execute(new Runnable() {
            @Override
            public void run() {
                keepAliveLoop(active);
            }
        });
        return url;
    }

    synchronized void stop() {
        ServerSocket active = server;
        server = null;
        url = "";
        if (active != null) {
            try {
                active.close();
            } catch (IOException ignored) {
                // schon zu
            }
        }
        for (Client client : clients) client.close();
        clients.clear();
    }

    String status() {
        ServerSocket active = server;
        return active != null && !active.isClosed() ? url : "";
    }

    int clientCount() {
        return clients.size();
    }

    void push(final String json) {
        if (json == null || json.indexOf('\n') >= 0) return;
        lastState = json;
        if (clients.isEmpty()) return;
        pool.execute(new Runnable() {
            @Override
            public void run() {
                broadcast(json);
            }
        });
    }

    private void broadcast(String json) {
        byte[] data = ("data: " + json + "\n\n").getBytes(StandardCharsets.UTF_8);
        for (Client client : clients) {
            if (!client.write(data)) {
                clients.remove(client);
                client.close();
            }
        }
    }

    private void keepAliveLoop(ServerSocket active) {
        byte[] ping = ": ping\n\n".getBytes(StandardCharsets.UTF_8);
        while (server == active && !active.isClosed()) {
            try {
                Thread.sleep(15000);
            } catch (InterruptedException e) {
                return;
            }
            for (Client client : clients) {
                if (!client.write(ping)) {
                    clients.remove(client);
                    client.close();
                }
            }
        }
    }

    private void acceptLoop(ServerSocket active) {
        while (!active.isClosed()) {
            try {
                final Socket socket = active.accept();
                pool.execute(new Runnable() {
                    @Override
                    public void run() {
                        handle(socket);
                    }
                });
            } catch (IOException e) {
                return;
            }
        }
    }

    private void handle(Socket socket) {
        boolean keepOpen = false;
        try {
            socket.setSoTimeout(10000);
            String request = readRequestLine(socket.getInputStream());
            if (request == null) return;
            String[] parts = request.split(" ");
            if (parts.length < 2 || !"GET".equals(parts[0])) {
                respond(socket.getOutputStream(), 405, "text/plain", "Method Not Allowed".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String path = parts[1];
            int query = path.indexOf('?');
            if (query >= 0) path = path.substring(0, query);

            if ("/events".equals(path)) {
                socket.setSoTimeout(0);
                keepOpen = openEventStream(socket);
                return;
            }
            if ("/state".equals(path)) {
                respond(socket.getOutputStream(), 200, "application/json", lastState.getBytes(StandardCharsets.UTF_8));
                return;
            }
            if ("/".equals(path)) path = "/index.html";
            if (path.contains("..") || path.contains("\\")) {
                respond(socket.getOutputStream(), 400, "text/plain", "Bad Request".getBytes(StandardCharsets.UTF_8));
                return;
            }
            byte[] body = readAsset("www" + path);
            if (body == null) {
                respond(socket.getOutputStream(), 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
            } else {
                respond(socket.getOutputStream(), 200, mimeType(path), body);
            }
        } catch (IOException ignored) {
            // Verbindung vom Fernseher abgebrochen
        } finally {
            if (!keepOpen) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // egal
                }
            }
        }
    }

    private boolean openEventStream(Socket socket) throws IOException {
        OutputStream out = socket.getOutputStream();
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: text/event-stream; charset=utf-8\r\n"
                + "Cache-Control: no-cache, no-store\r\n"
                + "Connection: keep-alive\r\n"
                + "X-Accel-Buffering: no\r\n\r\n"
                + "retry: 1500\n\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(("data: " + lastState + "\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
        clients.add(new Client(socket, out));
        return true;
    }

    private static String readRequestLine(InputStream in) throws IOException {
        // Erste Zeile ist die Anfrage; die übrigen Header lesen wir bis zur Leerzeile und verwerfen sie.
        StringBuilder line = new StringBuilder();
        String first = null;
        int c;
        int total = 0;
        while (total < 16384 && (c = in.read()) != -1) {
            total++;
            if (c == '\n') {
                String text = line.toString().trim();
                line.setLength(0);
                if (first == null) {
                    first = text;
                } else if (text.isEmpty()) {
                    break;
                }
                continue;
            }
            line.append((char) c);
        }
        return first == null || first.isEmpty() ? null : first;
    }

    private byte[] readAsset(String path) {
        InputStream in = null;
        try {
            in = assets.open(path);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // egal
                }
            }
        }
    }

    private static void respond(OutputStream out, int code, String type, byte[] body) throws IOException {
        String reason = code == 200 ? "OK" : code == 404 ? "Not Found" : code == 405 ? "Method Not Allowed" : "Bad Request";
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + type + "; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private static String mimeType(String path) {
        String lower = path.toLowerCase();
        if (lower.endsWith(".html")) return "text/html";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".js")) return "application/javascript";
        if (lower.endsWith(".webmanifest") || lower.endsWith(".json")) return "application/manifest+json";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        return "application/octet-stream";
    }

    private static String findLocalIp() {
        String fallback = null;
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                String name = nif.getName().toLowerCase();
                for (InetAddress address : Collections.list(nif.getInetAddresses())) {
                    if (!(address instanceof Inet4Address) || !address.isSiteLocalAddress()) continue;
                    if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan")) {
                        return address.getHostAddress();
                    }
                    if (fallback == null && !name.startsWith("rmnet") && !name.startsWith("ccmni")) {
                        fallback = address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // keine Netzwerkschnittstelle lesbar
        }
        return fallback;
    }

    private static final class Client {
        private final Socket socket;
        private final OutputStream out;

        Client(Socket socket, OutputStream out) {
            this.socket = socket;
            this.out = out;
        }

        synchronized boolean write(byte[] data) {
            try {
                out.write(data);
                out.flush();
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // egal
            }
        }
    }
}
