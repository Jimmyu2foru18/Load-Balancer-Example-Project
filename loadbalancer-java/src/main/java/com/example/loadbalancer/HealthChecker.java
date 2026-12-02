package com.example.loadbalancer;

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
            s.connect(new java.net.InetSocketAddress(host, port), timeout * 1000);
            ok = true;
        } catch (Exception e) {
            ok = false;
        }
        if (ok) pool.markHealthy(backend);
        else pool.markUnhealthy(backend);
    }
}
