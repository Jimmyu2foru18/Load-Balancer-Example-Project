# Java Load Balancer — Step-by-Step Build Guide

This is a notebook-style walkthrough. Complete each step in order, then verify before moving on.

**Folder:** `loadbalancer-java/`
**Language:** Java 17+, stdlib only (`java.io`, `java.nio`, `java.net`, `javax.net.ssl`, `java.util.concurrent`)

---

## Step 0 — Scaffold the project

Create the folder structure:

```
loadbalancer-java/
├── src/main/java/com/example/loadbalancer/
│   └── backend/
├── client/
├── certs/
└── tests/
```

**Verify:** all folders exist.

---

## Step 1 — Round Robin scheduler

Goal: a thread-safe scheduler that cycles through backends using `AtomicInteger`.

Create `src/main/java/com/example/loadbalancer/RoundRobinScheduler.java`:

```java
package com.example.loadbalancer;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;


public class RoundRobinScheduler {
    private final List<String> backends;
    private final AtomicInteger index = new AtomicInteger(0);

    public RoundRobinScheduler(List<String> backends) {
        this.backends = List.copyOf(backends);
    }

    public String next() {
        if (backends.isEmpty()) return null;
        int i = index.getAndIncrement() % backends.size();
        return backends.get(i);
    }

    public int size() {
        return backends.size();
    }
}
```

**Verify:** compile and run a check:

```powershell
javac -d out src\main\java\com\example\loadbalancer\RoundRobinScheduler.java
java -cp out -ea com.example.loadbalancer.RoundRobinScheduler 2>$null
```

Better: write a tiny `Main.java` later, or test via `SchedulerTest` in Step 10.

Expected for 6 calls on ["b1","b2","b3"]: `b1, b2, b3, b1, b2, b3`.

---

## Step 2 — Backend pool

Goal: hold backends, track health, pick via scheduler, allow mark healthy/unhealthy.

Create `src/main/java/com/example/loadbalancer/BackendPool.java`:

```java
package com.example.loadbalancer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;


public class BackendPool {
    public final String name;
    public final List<String> backends;
    public final Set<String> healthy = new CopyOnWriteArraySet<>();
    private volatile RoundRobinScheduler scheduler;

    public BackendPool(String name, List<String> backends) {
        this.name = name;
        this.backends = List.copyOf(backends);
        this.healthy.addAll(backends);
        this.scheduler = new RoundRobinScheduler(new ArrayList<>(healthy));
    }

    public String pick() {
        java.util.List<String> h = new ArrayList<>(healthy);
        if (h.isEmpty()) return null;
        this.scheduler = new RoundRobinScheduler(h);
        return scheduler.next();
    }

    public void markHealthy(String backend) { healthy.add(backend); }
    public void markUnhealthy(String backend) { healthy.remove(backend); }
    public boolean isHealthy(String backend) { return healthy.contains(backend); }
    public int size() { return healthy.size(); }
}
```

**Verify:** compile:

```powershell
javac -d out src\main\java\com\example\loadbalancer\*.java
```

---

## Step 3 — Path router

Goal: map URL paths to pool names.

Create `src/main/java/com/example/loadbalancer/PathRouter.java`:

```java
package com.example.loadbalancer;

import java.util.Map;


public class PathRouter {
    private final Map<String, String> routes;
    private final String defaultPool;

    public PathRouter(Map<String, String> routes, String defaultPool) {
        this.routes = Map.copyOf(routes);
        this.defaultPool = defaultPool;
    }

    public String route(String path) {
        for (Map.Entry<String, String> e : routes.entrySet()) {
            if (path.startsWith(e.getKey())) return e.getValue();
        }
        return defaultPool;
    }
}
```

**Verify:** compile.

---

## Step 4 — Config parser

Goal: parse `--mode`, `--port`, `--backends`, `--cert`, `--key`, `--health-interval` from args.

Create `src/main/java/com/example/loadbalancer/Config.java`:

```java
package com.example.loadbalancer;

import java.util.ArrayList;
import java.util.List;


public class Config {
    public String mode = "l7";
    public int port = 8080;
    public List<String> backends = new ArrayList<>();
    public String certFile = null;
    public String keyFile = null;
    public int healthInterval = 5;

    public static Config parse(String[] args) {
        Config c = new Config();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--mode": c.mode = args[++i]; break;
                case "--port": c.port = Integer.parseInt(args[++i]); break;
                case "--backends":
                    for (String b : args[++i].split(",")) {
                        b = b.trim();
                        if (!b.isEmpty()) c.backends.add(b);
                    }
                    break;
                case "--cert": c.certFile = args[++i]; break;
                case "--key": c.keyFile = args[++i]; break;
                case "--health-interval": c.healthInterval = Integer.parseInt(args[++i]); break;
            }
        }
        return c;
    }

    public List<String[]> parsedBackends() {
        List<String[]> out = new ArrayList<>();
        for (String b : backends) {
            int idx = b.lastIndexOf(":");
            out.add(new String[]{b.substring(0, idx), b.substring(idx + 1)});
        }
        return out;
    }
}
```

**Verify:** compile.

---

## Step 5 — Health checker

Goal: periodically TCP-connect to each backend; mark healthy/unhealthy.

Create `src/main/java/com/example/loadbalancer/HealthChecker.java`:

```java
package com.example.loadbalancer;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;


public class HealthChecker {
    private final List<BackendPool> pools;
    private final int interval;
    private final int timeout;
    private volatile boolean running = false;
    private ScheduledExecutorService scheduler;

    public HealthChecker(List<BackendPool> pools, int interval, int timeout) {
        this.pools = pools;
        this.interval = interval;
        this.timeout = timeout;
    }

    public void start() {
        running = true;
        scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleAtFixedRate(this::checkAll, 0, interval, TimeUnit.SECONDS);
    }

    public void stop() {
        running = false;
        if (scheduler != null) scheduler.shutdownNow();
    }

    private void checkAll() {
        if (!running) return;
        for (BackendPool pool : pools) {
            for (String backend : pool.backends) {
                check(pool, backend);
            }
        }
    }

    private void check(BackendPool pool, String backend) {
        String[] parts = backend.split(":");
        String host = parts[0];
        int port = Integer.parseInt(parts[1]);
        boolean ok = false;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), timeout * 1000);
            ok = true;
        } catch (Exception e) {
            ok = false;
        }
        if (ok) pool.markHealthy(backend);
        else pool.markUnhealthy(backend);
    }
}
```

**Verify:** compile.

---

## Step 6 — TLS context

Goal: build an `SSLContext` from a PKCS12 keystore for server-side TLS termination.

Create `src/main/java/com/example/loadbalancer/TlsContext.java`:

```java
package com.example.loadbalancer;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.FileInputStream;
import java.security.KeyStore;


public class TlsContext {
    public static SSLContext serverContext(String keystorePath, String storePass) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (FileInputStream fis = new FileInputStream(keystorePath)) {
            ks.load(fis, storePass.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, storePass.toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }
}
```

**Verify:** generate a keystore:

```powershell
keytool -genkeypair -alias server -keyalg RSA -keystore certs\server.p12 -storetype PKCS12 -storepass changeit -keypass changeit -dname "CN=localhost" -validity 365
```

Then compile `TlsContext.java`.

---

## Step 7 — Simulated backend server

Goal: a raw `java.io` HTTP backend that echoes `X-Backend-Id`, path, method, Host.

Create `src/main/java/com/example/loadbalancer/backend/HttpBackend.java`:

```java
package com.example.loadbalancer.backend;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.StringTokenizer;


public class HttpBackend {
    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8081;
        String id = args.length > 1 ? args[1] : "backend-" + port;
        try (ServerSocket ss = new ServerSocket()) {
            ss.setReuseAddress(true);
            ss.bind(new java.net.InetSocketAddress(port));
            System.out.println("[backend] " + id + " on :" + port);
            while (true) {
                Socket client = ss.accept();
                new Thread(() -> handle(client, id)).start();
            }
        }
    }

    private static void handle(Socket client, String id) {
        try (Socket c = client) {
            c.setSoTimeout(10000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(c.getInputStream()));
            OutputStream out = c.getOutputStream();
            String requestLine = reader.readLine();
            if (requestLine == null) return;

            StringTokenizer st = new StringTokenizer(requestLine);
            String method = st.nextToken();
            String path = st.hasMoreTokens() ? st.nextToken() : "/";

            String host = "";
            String line;
            while (!(line = reader.readLine()).isEmpty()) {
                if (line.toLowerCase().startsWith("host:")) {
                    host = line.substring(line.indexOf(':') + 1).trim();
                }
            }

            String body = "Backend: " + id + "\n"
                    + "Path: " + path + "\n"
                    + "Method: " + method + "\n"
                    + "Host: " + host + "\n"
                    + "X-Forwarded-For: " + client.getInetAddress().getHostAddress() + "\n";
            byte[] bytes = body.getBytes();

            PrintWriter pw = new PrintWriter(out);
            pw.print("HTTP/1.1 200 OK\r\n");
            pw.print("Content-Type: text/plain\r\n");
            pw.print("Content-Length: " + bytes.length + "\r\n");
            pw.print("X-Backend-Id: " + id + "\r\n");
            pw.print("Connection: close\r\n");
            pw.print("\r\n");
            pw.flush();
            out.write(bytes);
            out.flush();
        } catch (IOException ignored) {}
    }
}
```

**Verify:** `java -cp out com.example.loadbalancer.backend.HttpBackend 8081 backend-1`, then `curl http://localhost:8081/test` — returns `Backend: backend-1`.

---

## Step 8 — Layer 4 TCP proxy (java.io + java.nio)

Goal: accept raw TCP connections, pick backend via Round Robin, relay bytes bidirectionally using NIO channels.

Create `src/main/java/com/example/loadbalancer/L4Proxy.java`:

```java
package com.example.loadbalancer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;


public class L4Proxy implements Runnable {
    private final int port;
    private final BackendPool pool;
    private volatile boolean running = false;

    public L4Proxy(int port, BackendPool pool) {
        this.port = port;
        this.pool = pool;
    }

    @Override
    public void run() {
        running = true;
        try (ServerSocket ss = new ServerSocket()) {
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port));
            System.out.println("[L4] Listening on :" + port + ", backends=" + pool.backends);
            while (running) {
                Socket client = ss.accept();
                String backend = pool.pick();
                if (backend == null) {
                    client.close();
                    continue;
                }
                new Thread(() -> relay(client, backend)).start();
            }
        } catch (IOException e) {
            if (running) e.printStackTrace();
        }
    }

    private void relay(Socket client, String backend) {
        String[] parts = backend.split(":");
        try (Socket upstream = new Socket(parts[0], Integer.parseInt(parts[1]))) {
            ReadableByteChannel in1 = Channels.newChannel(client.getInputStream());
            WritableByteChannel out1 = Channels.newChannel(upstream.getOutputStream());
            ReadableByteChannel in2 = Channels.newChannel(upstream.getInputStream());
            WritableByteChannel out2 = Channels.newChannel(client.getOutputStream());

            Thread t1 = new Thread(() -> pump(in1, out1));
            Thread t2 = new Thread(() -> pump(in2, out2));
            t1.start(); t2.start();
            try { t1.join(); t2.join(); } catch (InterruptedException ignored) {}
        } catch (Exception e) {
            pool.markUnhealthy(backend);
        } finally {
            try { client.close(); } catch (Exception ignored) {}
        }
    }

    private void pump(ReadableByteChannel src, WritableByteChannel dst) {
        ByteBuffer buf = ByteBuffer.allocate(65536);
        try {
            while (src.read(buf) > 0) {
                buf.flip();
                while (buf.hasRemaining()) {
                    dst.write(buf);
                }
                buf.clear();
            }
        } catch (IOException ignored) {}
    }

    public void stop() { running = false; }
}
```

**Verify:** compile; start backends + L4 proxy on 9000; `nc -vz localhost 9000`.

---

## Step 9 — Layer 7 HTTP(S) proxy (java.io raw sockets)

Goal: parse HTTP manually with `java.io`, route by path, forward to backend via `HttpURLConnection`, return response; TLS via `SSLServerSocket`.

Create `src/main/java/com/example/loadbalancer/L7Proxy.java`:

```java
package com.example.loadbalancer;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;


public class L7Proxy implements Runnable {
    private final int port;
    private final PathRouter router;
    private final java.util.Map<String, BackendPool> pools;
    private final String certFile;
    private final String keyFile;
    private volatile boolean running = false;

    public L7Proxy(int port, PathRouter router, java.util.Map<String, BackendPool> pools,
                   String certFile, String keyFile) {
        this.port = port;
        this.router = router;
        this.pools = pools;
        this.certFile = certFile;
        this.keyFile = keyFile;
    }

    @Override
    public void run() {
        running = true;
        ServerSocket serverSocket = null;
        try {
            if (certFile != null && keyFile != null) {
                javax.net.ssl.SSLContext ctx = TlsContext.serverContext(certFile, "changeit");
                SSLServerSocketFactory ssf = ctx.getServerSocketFactory();
                serverSocket = ssf.createServerSocket(port, 50, null);
                ((SSLServerSocket) serverSocket).setNeedClientAuth(false);
                ((SSLServerSocket) serverSocket).setWantClientAuth(false);
            } else {
                serverSocket = new ServerSocket();
            }
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(port));
            String scheme = (certFile != null) ? "https" : "http";
            System.out.println("[L7] Listening on :" + port + " (" + scheme + "), pools=" + pools.keySet());
            while (running) {
                Socket client = serverSocket.accept();
                new Thread(() -> handleClient(client)).start();
            }
        } catch (Exception e) {
            if (running) e.printStackTrace();
        } finally {
            try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) {}
        }
    }

    private void handleClient(Socket client) {
        try (Socket c = client) {
            c.setSoTimeout(10000);
            InputStream in = c.getInputStream();
            OutputStream out = c.getOutputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in));

            String requestLine = reader.readLine();
            if (requestLine == null || requestLine.isEmpty()) return;

            StringTokenizer st = new StringTokenizer(requestLine);
            String method = st.nextToken();
            String path = st.nextToken();

            Map<String, String> headers = new HashMap<>();
            String line;
            while (!(line = reader.readLine()).isEmpty()) {
                int idx = line.indexOf(':');
                if (idx > 0) {
                    headers.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
                }
            }

            int contentLength = 0;
            String cl = headers.get("Content-Length");
            if (cl != null) contentLength = Integer.parseInt(cl);
            byte[] body = new byte[0];
            if (contentLength > 0) {
                body = readNBytes(in, contentLength);
            }

            String poolName = router.route(path);
            BackendPool pool = pools.get(poolName);
            String backend = pool != null ? pool.pick() : null;
            if (backend == null) {
                String msg = "HTTP/1.1 503 No healthy backend\r\nContent-Length: 21\r\nConnection: close\r\n\r\n503 No healthy backend\n";
                out.write(msg.getBytes());
                out.flush();
                return;
            }

            String[] parts = backend.split(":");
            String target = "http://" + parts[0] + ":" + parts[1] + path;
            try {
                URL url = new URL(target);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod(method);
                conn.setInstanceFollowRedirects(false);
                conn.setDoOutput(true);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    String key = e.getKey();
                    if (key.equalsIgnoreCase("Host") || key.equalsIgnoreCase("Connection")) continue;
                    conn.addRequestProperty(key, e.getValue());
                }
                conn.addRequestProperty("X-Forwarded-For", client.getInetAddress().getHostAddress());
                conn.addRequestProperty("Connection", "close");
                if (body.length > 0) {
                    conn.addRequestProperty("Content-Length", String.valueOf(body.length));
                    try (OutputStream os = conn.getOutputStream()) { os.write(body); }
                }
                int respCode = conn.getResponseCode();
                Map<String, List<String>> respHeaders = conn.getHeaderFields();

                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                PrintWriter pw = new PrintWriter(baos);
                pw.print("HTTP/1.1 " + respCode + " " + conn.getResponseMessage() + "\r\n");
                for (Map.Entry<String, List<String>> e : respHeaders.entrySet()) {
                    if (e.getKey() == null) continue;
                    for (String v : e.getValue()) {
                        pw.print(e.getKey() + ": " + v + "\r\n");
                    }
                }
                pw.print("Connection: close\r\n");
                pw.flush();
                out.write(baos.toByteArray());

                InputStream respIn = conn.getInputStream();
                byte[] respBody = readAllBytes(respIn);
                String clHeader = "Content-Length: " + respBody.length + "\r\n";
                out.write(clHeader.getBytes());
                out.write("\r\n".getBytes());
                out.write(respBody);
                out.flush();
                conn.disconnect();
            } catch (Exception ex) {
                pool.markUnhealthy(backend);
                String msg = "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 17\r\nConnection: close\r\n\r\n502 Bad Gateway\n";
                out.write(msg.getBytes());
                out.flush();
            }
        } catch (IOException ignored) {}
    }

    private byte[] readNBytes(InputStream in, int n) throws IOException {
        byte[] buf = new byte[n];
        int total = 0;
        while (total < n) {
            int r = in.read(buf, total, n - total);
            if (r < 0) break;
            total += r;
        }
        if (total == n) return buf;
        byte[] trimmed = new byte[total];
        System.arraycopy(buf, 0, trimmed, 0, total);
        return trimmed;
    }

    private byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) != -1) {
            baos.write(buf, 0, r);
        }
        return baos.toByteArray();
    }

    public void stop() { running = false; }
}
```

**Verify:** compile all main sources.

---

## Step 10 — Main entry point

Goal: CLI that wires backends, pools, health checker, and proxy together.

Create `src/main/java/com/example/loadbalancer/Main.java`:

```java
package com.example.loadbalancer;

import com.example.loadbalancer.backend.HttpBackend;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;


public class Main {
    public static void main(String[] args) throws Exception {
        Config cfg = Config.parse(args);

        List<BackendPool> poolList = new ArrayList<>();
        Map<String, BackendPool> pools = new ConcurrentHashMap<>();

        List<String[]> parsed = cfg.parsedBackends();
        BackendPool defaultPool = new BackendPool("default", cfg.backends);
        pools.put("default", defaultPool);
        poolList.add(defaultPool);

        PathRouter router = new PathRouter(Map.of("/api", "api", "/static", "static"), "default");
        pools.put("api", new BackendPool("api", cfg.backends));
        pools.put("static", new BackendPool("static", cfg.backends));
        poolList.add(pools.get("api"));
        poolList.add(pools.get("static"));

        HealthChecker checker = new HealthChecker(poolList, cfg.healthInterval, 2);
        checker.start();

        // Start simulated backends automatically
        for (String[] p : parsed) {
            int port = Integer.parseInt(p[1]);
            String id = "backend-" + port;
            ProcessBuilder pb = new ProcessBuilder(
                "java", "-cp", "out", "com.example.loadbalancer.backend.HttpBackend",
                String.valueOf(port), id);
            pb.inheritIO();
            pb.start();
        }
        Thread.sleep(1000);

        Runnable proxy;
        if ("l4".equalsIgnoreCase(cfg.mode)) {
            proxy = new L4Proxy(cfg.port, defaultPool);
        } else {
            proxy = new L7Proxy(cfg.port, router, pools, cfg.certFile, cfg.keyFile);
        }
        new Thread(proxy).start();

        Runtime.getRuntime().addShutdownHook(new Thread(checker::stop));

        System.out.println("Press Ctrl+C to stop.");
        while (true) { Thread.sleep(1000); }
    }
}
```

**Verify:** compile everything:

```powershell
javac -d out src\main\java\com\example\loadbalancer\*.java src\main\java\com\example\loadbalancer\backend\*.java
```

---

## Step 11 — Load client

Goal: send repeated requests, tally `X-Backend-Id`, verify Round Robin distribution.

Create `client/LoadClient.java`:

```java
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;


public class LoadClient {
    public static void main(String[] args) throws Exception {
        String urlStr = null;
        int count = 30;
        boolean insecure = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--url": urlStr = args[++i]; break;
                case "--count": count = Integer.parseInt(args[++i]); break;
                case "--insecure": insecure = true; break;
            }
        }
        if (urlStr == null) { System.err.println("Usage: --url <url> --count <n> [--insecure]"); System.exit(1); }

        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < count; i++) {
            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            if (insecure && url.getProtocol().equals("https")) {
                HttpsURLConnection hconn = (HttpsURLConnection) conn;
                hconn.setSSLSocketFactory(HttpsURLConnection.getDefaultSSLSocketFactory());
                hconn.setHostnameVerifier((hostname, session) -> true);
                conn = hconn;
            }
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            try {
                conn.getInputStream().readAllBytes();
                String backend = conn.getHeaderField("X-Backend-Id");
                counts.merge(backend == null ? "unknown" : backend, 1, Integer::sum);
                System.out.println("[" + (i + 1) + "/" + count + "] " + conn.getResponseCode() + " -> " + backend);
            } catch (Exception e) {
                System.out.println("[" + (i + 1) + "/" + count + "] ERROR: " + e.getMessage());
            } finally {
                conn.disconnect();
            }
        }
        System.out.println("\nDistribution:");
        counts.entrySet().stream()
            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
            .forEach(e -> System.out.println("  " + e.getKey() + ": " + e.getValue()));
    }
}
```

**Verify:** `javac -cp out -d client client\LoadClient.java`, then run against the LB.

---

## Step 12 — Unit tests

Goal: automated checks for scheduler and router.

Create `tests/SchedulerTest.java`:

```java
import com.example.loadbalancer.RoundRobinScheduler;
import java.util.*;
import java.util.stream.Collectors;


public class SchedulerTest {
    public static void main(String[] args) {
        RoundRobinScheduler s = new RoundRobinScheduler(Arrays.asList("b1","b2","b3"));
        Map<String,Integer> c = new HashMap<>();
        for (int i = 0; i < 300; i++) {
            String b = s.next();
            c.merge(b, 1, Integer::sum);
        }
        System.out.println("Distribution: " + c);
        assert c.get("b1") == 100 : "b1=" + c.get("b1");
        assert c.get("b2") == 100 : "b2=" + c.get("b2");
        assert c.get("b3") == 100 : "b3=" + c.get("b3");

        RoundRobinScheduler empty = new RoundRobinScheduler(Collections.emptyList());
        assert empty.next() == null : "empty should return null";

        System.out.println("SchedulerTest PASSED");
    }
}
```

Create `tests/PathRouterTest.java`:

```java
import com.example.loadbalancer.PathRouter;
import java.util.Map;


public class PathRouterTest {
    public static void main(String[] args) {
        PathRouter r = new PathRouter(Map.of("/api","api","/static","static"), "default");
        check("api", r.route("/api/users"));
        check("api", r.route("/api/"));
        check("static", r.route("/static/css/style.css"));
        check("default", r.route("/other"));
        check("default", r.route("/"));
        System.out.println("PathRouterTest PASSED");
    }

    static void check(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
```

**Verify:**

```powershell
javac -cp out -d out tests\*.java
java -ea -cp out SchedulerTest
java -ea -cp out PathRouterTest
```

Both should print PASSED.

---

## Step 13 — End-to-end verification

Goal: confirm distribution, path routing, TLS termination, and headers.

**1. Start backends + LB:**

```powershell
javac -d out src\main\java\com\example\loadbalancer\*.java src\main\java\com\example\loadbalancer\backend\*.java

# Terminal 1-3: backends (or let Main start them)
java -cp out com.example.loadbalancer.backend.HttpBackend 8081 backend-1
java -cp out com.example.loadbalancer.backend.HttpBackend 8082 backend-2
java -cp out com.example.loadbalancer.backend.HttpBackend 8083 backend-3

# Terminal 4: L7 HTTP load balancer
java -cp out com.example.loadbalancer.Main --mode l7 --port 8090 --backends localhost:8081,localhost:8082,localhost:8083
```

**2. Distribution test:**

```powershell
javac -cp out -d client client\LoadClient.java
java -cp client LoadClient --url http://localhost:8090/api/test --count 30
```

Expected: perfect `b2→b3→b1→b2→b3→b1...` rotation (10 each).

**3. Path routing:**

```powershell
curl.exe -s --max-time 5 http://localhost:8090/api/users | findstr "Backend:"
curl.exe -s --max-time 5 http://localhost:8090/static/css/style.css | findstr "Backend:"
curl.exe -s --max-time 5 http://localhost:8090/other | findstr "Backend:"
```

**4. HTTPS (TLS termination):**

```powershell
keytool -genkeypair -alias server -keyalg RSA -keystore certs\server.p12 -storetype PKCS12 -storepass changeit -keypass changeit -dname "CN=localhost" -validity 365

java -cp out com.example.loadbalancer.Main --mode l7 --port 8443 --backends localhost:8081,localhost:8082,localhost:8083 --cert certs\server.p12 --key changeit

java -cp client LoadClient --url https://localhost:8443/api/test --count 10 --insecure
```

**5. Header inspection:**

```powershell
curl.exe -s --max-time 5 -H "X-Custom: myvalue" http://localhost:8090/api/test | findstr "X-Forwarded-For"
```

---

## Complete command reference

```powershell
# Build
javac -d out src\main\java\com\example\loadbalancer\*.java src\main\java\com\example\loadbalancer\backend\*.java

# Run L7 HTTP
java -cp out com.example.loadbalancer.Main --mode l7 --port 8080 --backends localhost:8081,localhost:8082,localhost:8083

# Run L7 HTTPS
java -cp out com.example.loadbalancer.Main --mode l7 --port 8443 --backends localhost:8081,localhost:8082,localhost:8083 --cert certs\server.p12 --key changeit

# Run L4 TCP
java -cp out com.example.loadbalancer.Main --mode l4 --port 9000 --backends localhost:8081,localhost:8082,localhost:8083

# Build client
javac -cp out -d client client\LoadClient.java

# Distribution test
java -cp client LoadClient --url http://localhost:8080/api/test --count 30

# Tests
javac -cp out -d out tests\*.java
java -ea -cp out SchedulerTest
java -ea -cp out PathRouterTest
```
