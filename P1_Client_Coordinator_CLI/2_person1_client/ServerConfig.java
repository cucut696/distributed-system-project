import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/** Reads servers.properties: server addresses and timeouts. */
public final class ServerConfig {

    public static final class Endpoint {
        public final int id;
        public final String host;
        public final int port;

        Endpoint(int id, String host, int port) {
            this.id = id;
            this.host = host;
            this.port = port;
        }

        @Override
        public String toString() {
            return host + ":" + port;
        }
    }

    public final List<Endpoint> servers;
    public final String registryName;
    public final long timeoutSeconds;
    public final long pingTimeoutSeconds;
    public final long heartbeatIntervalSeconds;
    public final int heartbeatMaxFailures;
    public final long cancelGraceSeconds;

    private ServerConfig(List<Endpoint> servers, Properties p) {
        this.servers = Collections.unmodifiableList(servers);
        this.registryName = p.getProperty("registry.name", SearchServer.BIND_NAME).trim();
        this.timeoutSeconds = positive(p, "timeout.seconds", 7200);
        this.pingTimeoutSeconds = positive(p, "ping.timeout.seconds", 5);
        this.heartbeatIntervalSeconds = positive(p, "heartbeat.interval.seconds", 2);
        this.heartbeatMaxFailures = (int) positive(p, "heartbeat.max.failures", 3);
        this.cancelGraceSeconds = positive(p, "cancel.grace.seconds", 10);
    }

    private static long positive(Properties p, String key, long def) {
        String v = p.getProperty(key);
        if (v == null || v.trim().isEmpty()) {
            return def;
        }
        try {
            long n = Long.parseLong(v.trim());
            if (n < 1) {
                throw new NumberFormatException();
            }
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Config value " + key + " must be a positive whole number (got '" + v + "')");
        }
    }

    public static ServerConfig load(String path) throws IOException {
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(path)) {
            p.load(in);
        }
        List<Endpoint> list = new ArrayList<>();
        for (int id = 1; ; id++) {
            String v = p.getProperty("server." + id);
            if (v == null) {
                break;
            }
            v = v.trim();
            int colon = v.lastIndexOf(':');
            if (colon <= 0 || colon == v.length() - 1) {
                throw new IllegalArgumentException("server." + id + " must look like host:port (got '" + v + "')");
            }
            String host = v.substring(0, colon).trim();
            int port;
            try {
                port = Integer.parseInt(v.substring(colon + 1).trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("server." + id + " has a port that is not a number: '" + v + "'");
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("server." + id + " port must be 1-65535 (got " + port + ")");
            }
            list.add(new Endpoint(id, host, port));
        }
        if (list.isEmpty()) {
            throw new IllegalArgumentException("No servers defined in " + path + " (expected server.1=host:port)");
        }
        return new ServerConfig(list, p);
    }
}
