package com.example.loadbalancer;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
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
