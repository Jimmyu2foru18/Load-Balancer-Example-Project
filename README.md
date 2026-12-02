# Load Balancer Example Project

Comprehensive load balancer system implemented in **Python** and **Java** (stdlib-only), demonstrating Layer 4 (TCP/UDP) and Layer 7 (HTTP/HTTPS) load balancing with Round Robin scheduling, path-based routing, TLS termination, header inspection, and active health checks.

## Project Structure

```
Load Balancer Example Project/
├── loadbalancer-python/   # Python 3.11+ implementation (stdlib-only)
├── loadbalancer-java/     # Java 17+ implementation (stdlib-only)
└── README.md              # this file
```

## Versions

| Version | Folder | Language | Key Technologies |
|---|---|---|---|
| Python | `loadbalancer-python/` | Python 3.11+ | `socketserver`, `http.server`, `ssl`, `threading` |
| Java | `loadbalancer-java/` | Java 17+ | `com.sun.net.httpserver`, `java.net`, `javax.net.ssl` |

Both versions implement identical concepts for direct comparison.

## What Each Version Demonstrates

1. **Round Robin scheduling** — thread-safe, deterministic distribution across backends
2. **Layer 4 (TCP) proxy** — raw byte relay between client and selected backend
3. **Layer 7 (HTTP/HTTPS) proxy** — full HTTP proxy with request/response forwarding
4. **Path-based routing** — `/api` vs `/static` vs default pool selection
5. **TLS termination** — LB terminates HTTPS; talks to backends over plain HTTP
6. **Header inspection** — `X-Forwarded-For`, `Host`, `User-Agent` forwarded/logged
7. **Active health checks** — periodic TCP connect probes; unhealthy backends removed from rotation
8. **X-Backend-Id** — response header identifying which backend served each request (for distribution verification)

## Quick Start — Python

```powershell
# 1. Generate self-signed cert (for HTTPS mode)
openssl req -x509 -newkey rsa:2048 -keyout certs\server.key -out certs\server.crt -days 365 -nodes -subj "/CN=localhost"

# 2. Start 3 backends (separate terminals)
python backends\http_backend.py 8081 backend-1
python backends\http_backend.py 8082 backend-2
python backends\http_backend.py 8083 backend-3

# 3. Start L7 load balancer (HTTP)
python src\main.py --mode l7 --port 8080 --backends localhost:8081,localhost:8082,localhost:8083

# 4. Start L7 load balancer (HTTPS with TLS termination)
python src\main.py --mode l7 --port 8443 --backends localhost:8081,localhost:8082,localhost:8083 --cert certs\server.crt --key certs\server.key

# 5. Start L4 load balancer (TCP)
python src\main.py --mode l4 --port 9000 --backends localhost:8081,localhost:8082,localhost:8083

# 6. Test distribution
python client\load_client.py --url http://localhost:8080/api/test --count 30

# 7. Test path routing
python client\load_client.py --url http://localhost:8080/api/users --count 10
python client\load_client.py --url http://localhost:8080/static/css/style.css --count 10

# 8. Run unit tests
python -m unittest discover -s tests -v
```

## Quick Start — Java

```powershell
# 1. Generate self-signed PKCS12 keystore (for HTTPS mode)
keytool -genkeypair -alias server -keyalg RSA -keystore certs\server.p12 -storetype PKCS12 -storepass changeit -keypass changeit -dname "CN=localhost" -validity 365

# 2. Build
javac -d out src\main\java\com\example\loadbalancer\*.java src\main\java\com\example\loadbalancer\backend\*.java

# 3. Start 3 backends (separate terminals)
java -cp out com.example.loadbalancer.backend.HttpBackend 8081 backend-1
java -cp out com.example.loadbalancer.backend.HttpBackend 8082 backend-2
java -cp out com.example.loadbalancer.backend.HttpBackend 8083 backend-3

# 4. Start L7 load balancer (HTTP)
java -cp out com.example.loadbalancer.Main --mode l7 --port 8080 --backends localhost:8081,localhost:8082,localhost:8083

# 5. Start L7 load balancer (HTTPS)
java -cp out com.example.loadbalancer.Main --mode l7 --port 8443 --backends localhost:8081,localhost:8082,localhost:8083 --cert certs\server.p12 --key changeit

# 6. Start L4 load balancer (TCP)
java -cp out com.example.loadbalancer.Main --mode l4 --port 9000 --backends localhost:8081,localhost:8082,localhost:8083

# 7. Build and run test client
javac -cp out -d client client\LoadClient.java
java -cp client LoadClient --url http://localhost:8080/api/test --count 30

# 8. Run unit tests
javac -cp out -d out tests\*.java
java -ea -cp out SchedulerTest
java -ea -cp out PathRouterTest
```

## Verified Behavior (tested)

- **Round Robin distribution**: 30 requests across 3 backends → 10/10/10 (Python) and perfect `b2→b3→b1→...` rotation (Java)
- **Path routing**: `/api/*`, `/static/*`, and default paths all return 200 from correct pools
- **Header inspection**: `X-Forwarded-For`, `Host` forwarded to backends and visible in responses
- **TLS termination**: HTTPS client → LB (terminates TLS) → HTTP backend

## Testing & Validation Strategy

See the per-version `README.md` and `tests/` directories for unit tests covering:
- Scheduler distribution accuracy
- Path-based routing (`/api` vs `/static` vs default)
- L4/L7 traffic distribution
- Health check failover (unhealthy backends excluded)
- TLS termination

## Architecture

```
Client ──┬─► [L4 TCP Proxy] ──► Round Robin ──► Backend Pool (TCP relay)
         │
         └─► [L7 HTTP(S) Proxy] ──► PathRouter ──► Pool (/api|/static|default)
                                              │
                                              ▼
                                         Round Robin ──► Backend (HTTP)
                                              │
                                      Health Checker (TCP probe)
                                              │
                                      Unhealthy → excluded from rotation
```

## Out of Scope

- Load algorithms beyond Round Robin (least-connections, IP hash)
- Dynamic configuration reload
- Production TLS (CA-signed certs, cert rotation)
- UDP health checks
- Async/non-blocking I/O (thread-per-connection model used)
