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
