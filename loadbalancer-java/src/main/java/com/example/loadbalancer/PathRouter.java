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
