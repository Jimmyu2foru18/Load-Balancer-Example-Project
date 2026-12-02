package com.example.lb;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;


public class LoadBalancerProxy {
    private final int port;
    private final LoadBalancer loadBalancer;
    private volatile boolean running = false;

    public LoadBalancerProxy(int port, LoadBalancer loadBalancer) {
        this.port = port;
        this.loadBalancer = loadBalancer;
    }

    public void start() throws IOException {
        running = true;
        try (ServerSocket ss = new ServerSocket()) {
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port));
            System.out.println("[LB] Listening on :" + port + ", backends=" + loadBalancer.getBackends());
            while (running) {
                Socket client = ss.accept();
                client.setSoTimeout(10000);
                String backend = loadBalancer.pickBackend();
                if (backend == null) {
                    client.close();
                    continue;
                }
                new Thread(() -> relay(client, backend)).start();
            }
        }
    }

    private void relay(Socket client, String backend) {
        String[] parts = backend.split(":");
        try (Socket upstream = new Socket(parts[0], Integer.parseInt(parts[1]))) {
            upstream.setSoTimeout(10000);
            Thread t1 = new Thread(() -> {
                try { pump(client.getInputStream(), upstream.getOutputStream()); } catch (IOException ignored) {}
            });
            Thread t2 = new Thread(() -> {
                try { pump(upstream.getInputStream(), client.getOutputStream()); } catch (IOException ignored) {}
            });
            t1.start(); t2.start();
            try { t1.join(10000); t2.join(10000); } catch (InterruptedException ignored) {}
        } catch (Exception e) {
            System.err.println("[LB] Relay error for " + backend + ": " + e.getMessage());
        } finally {
            try { client.close(); } catch (Exception ignored) {}
        }
    }

    private void pump(InputStream src, OutputStream dst) {
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = src.read(buf)) != -1) {
                dst.write(buf, 0, n);
                dst.flush();
            }
        } catch (IOException ignored) {}
    }

    public void stop() { running = false; }

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 9000;
        java.util.List<String> backends = java.util.List.of(
            "localhost:8081", "localhost:8082", "localhost:8083", "localhost:8084"
        );
        LoadBalancer lb = new LoadBalancer(port, backends);
        LoadBalancerProxy proxy = new LoadBalancerProxy(port, lb);
        proxy.start();
    }
}
