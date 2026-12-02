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
