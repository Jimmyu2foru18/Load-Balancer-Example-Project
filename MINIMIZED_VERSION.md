# Streamlined Load Balancer — Minimized Version

## Evaluation: What Is Strictly Necessary?

### Removed (not needed for core LB demo)

| Component | Why removed |
|---|---|
| Health checker | Background threads + failure detection add complexity; not needed to prove round-robin distribution |
| Path-based routing (`/api` vs `/static`) | Routing table adds indirection; a single pool suffices |
| TLS termination | SSL contexts, certs, keystore management — orthogonal to load balancing logic |
| Header inspection (`X-Forwarded-For`) | Useful for production, not for verifying distribution |
| Multiple pools / default pool | One pool is enough to demonstrate round-robin |
| Separate config/helper modules | Inline constants keep it minimal |

### Kept (core client-server LB with round-robin)

| Component | Purpose |
|---|---|
| Round Robin scheduler | Cycles through backends in order (thread-safe) |
| Backend pool | List of backend host:port addresses |
| Load balancer proxy | Accepts client TCP connections, picks backend, relays bytes |
| Backend servers | Serve requests and identify themselves via `X-Backend-Id` |
| Load client | Sends N requests, tallies distribution per backend |

---

## Project Structure

```
Load Balancer Example Project/
├── loadbalancer-minimal-python/
│   ├── scheduler.py   # Round Robin (threading.Lock)
│   ├── lb.py          # LoadBalancer (holds pool + scheduler)
│   ├── backend.py     # Simple HTTP backend
│   ├── lb_proxy.py    # TCP proxy (relays client <-> backend)
│   └── client.py      # Distribution test client
└── loadbalancer-minimal-java/
    ├── com\example\lb\
    │   ├── RoundRobinScheduler.java   # AtomicInteger scheduler
    │   ├── LoadBalancer.java          # Holds pool + scheduler
    │   ├── BackendServer.java         # Simple HTTP backend
    │   └── LoadBalancerProxy.java     # TCP proxy (java.io relay)
    └── LoadClient.java                # Distribution test client
```

---

## Build & Run — Python (stdlib only)

### Prerequisites
- Python 3.11+

### Terminal 1-4: Start 4 backends
```powershell
cd loadbalancer-minimal-python
python backend.py 8081 backend-1
python backend.py 8082 backend-2
python backend.py 8083 backend-3
python backend.py 8084 backend-4
```

### Terminal 5: Start load balancer
```powershell
python lb_proxy.py 9000
```

### Terminal 6: Run distribution test (3 clients)
```powershell
python client.py http://localhost:9000/ 3
```

Expected output: roughly even distribution across backend-1 through backend-4 (e.g., round-robin rotation across 4 servers).

### Quick verify with curl
```powershell
curl.exe -s http://localhost:9000/ | findstr "Backend:"
# Run 8x — expect rotating backend-1, backend-2, backend-3, backend-4, backend-1, ...
```

---

## Build & Run — Java (stdlib only: java.io, java.net)

### Prerequisites
- Java 17+

### Build
```powershell
cd loadbalancer-minimal-java
mkdir -p out
javac -d out com\example\lb\*.java LoadClient.java
```

### Terminal 1-4: Start 4 backends
```powershell
java -cp out com.example.lb.BackendServer 8081 backend-1
java -cp out com.example.lb.BackendServer 8082 backend-2
java -cp out com.example.lb.BackendServer 8083 backend-3
java -cp out com.example.lb.BackendServer 8084 backend-4
```

### Terminal 5: Start load balancer
```powershell
java -cp out com.example.lb.LoadBalancerProxy 9000
```

### Terminal 6: Run distribution test (3 clients)
```powershell
java -cp out LoadClient http://localhost:9000/ 3
```

Expected output: perfect rotation across 4 backends (e.g., `b1→b2→b3→b4...`).

### Quick verify with curl
```powershell
curl.exe -s http://localhost:9000/ | findstr "Backend:"
# Run 8x — expect rotating backend-1 through backend-4
```

---

## Verified Behavior

| Test | Python | Java |
|---|---|---|
| Round Robin (3 req, 4 backends) | ~1 each | Perfect `b1→b2→b3→b4...` |
| Single request returns 200 | Yes | Yes |
| `X-Backend-Id` header present | Yes | Yes |

---

## What Was Removed vs. Full Version

| Feature | Full version | Minimal version |
|---|---|---|
| Health checks | Active TCP probing | Removed |
| Path routing (`/api`, `/static`) | Router table | Removed (single pool) |
| TLS termination | SSL contexts / PKCS12 | Removed (HTTP only) |
| Header inspection | `X-Forwarded-For`, `Host` | Removed |
| Multiple pools | api / static / default | Removed (one pool) |
| Scheduler | Thread-safe `Lock` / `AtomicInteger` | Kept (simplified) |
| Proxy | Threading + byte relay | Kept (simplified) |
| Backend | ThreadingHTTPServer / ServerSocket | Kept (simplified) |
| Client | urllib + Counter | Kept (simplified) |
