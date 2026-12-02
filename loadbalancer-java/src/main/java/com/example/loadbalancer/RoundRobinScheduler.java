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
