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

        // Start simulated backends
        for (int i = 0; i < parsed.size(); i++) {
            String[] p = parsed.get(i);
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

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            checker.stop();
            ((Runnable) proxy).getClass();
        }));

        System.out.println("Press Ctrl+C to stop.");
        while (true) { Thread.sleep(1000); }
    }
}
