package com.example.lb;

import java.util.List;


public class LoadBalancer {
    private final int port;
    private final List<String> backends;
    private final RoundRobinScheduler scheduler;

    public LoadBalancer(int port, List<String> backends) {
        this.port = port;
        this.backends = List.copyOf(backends);
        this.scheduler = new RoundRobinScheduler(backends);
    }

    public String pickBackend() {
        return scheduler.next();
    }

    public int getPort() { return port; }
    public List<String> getBackends() { return backends; }
}
