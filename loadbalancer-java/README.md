# Java Load Balancer (java.io / java.nio, stdlib-only)

## Requirements
- Java 17+

## TLS setup (for L7 HTTPS mode)
Generate a self-signed PKCS12 keystore:
```powershell
keytool -genkeypair -alias server -keyalg RSA -keystore certs\server.p12 -storetype PKCS12 -storepass changeit -keypass changeit -dname "CN=localhost" -validity 365
```

## Build
```powershell
javac -d out src\main\java\com\example\loadbalancer\*.java src\main\java\com\example\loadbalancer\backend\*.java
```

## Start backends (3 instances, separate terminals)
```powershell
java -cp out com.example.loadbalancer.backend.HttpBackend 8081 backend-1
java -cp out com.example.loadbalancer.backend.HttpBackend 8082 backend-2
java -cp out com.example.loadbalancer.backend.HttpBackend 8083 backend-3
```

## Run L7 (HTTP/HTTPS) load balancer
```powershell
# HTTP
java -cp out com.example.loadbalancer.Main --mode l7 --port 8080 --backends localhost:8081,localhost:8082,localhost:8083

# HTTPS (TLS termination)
java -cp out com.example.loadbalancer.Main --mode l7 --port 8443 --backends localhost:8081,localhost:8082,localhost:8083 --cert certs\server.p12 --key changeit
```
Note: `--key` is the keystore password (`changeit`).

## Run L4 (TCP) load balancer
```powershell
java -cp out com.example.loadbalancer.Main --mode l4 --port 9000 --backends localhost:8081,localhost:8082,localhost:8083
```

## Build and run test client
```powershell
javac -cp out -d client client\LoadClient.java

# L7 Round Robin distribution
java -cp client LoadClient --url http://localhost:8080/api/test --count 30

# Path routing
java -cp client LoadClient --url http://localhost:8080/api/users --count 10
java -cp client LoadClient --url http://localhost:8080/static/css/style.css --count 10

# HTTPS (self-signed, insecure)
java -cp client LoadClient --url https://localhost:8443/api/test --count 30 --insecure
```

## Run unit tests
```powershell
javac -cp out -d out tests\*.java
java -ea -cp out SchedulerTest
java -ea -cp out PathRouterTest
```

## Technology stack (java.io / java.nio)

| Component | Technology |
|---|---|
| L4 TCP proxy | `java.net.ServerSocket`/`Socket` + `java.nio.channels` (ReadableByteChannel/WritableByteChannel, ByteBuffer) for bidirectional byte relay |
| L7 HTTP(S) proxy | `java.net.ServerSocket`/`Socket` + `java.io` (BufferedReader, PrintWriter, OutputStream) with manual HTTP request/response parsing |
| TLS termination | `javax.net.ssl.SSLContext`, `SSLServerSocketFactory`, `SSLServerSocket` |
| Backend server | `java.net.ServerSocket`/`Socket` + `java.io` (manual HTTP) |
| Scheduling | `java.util.concurrent.atomic.AtomicInteger` (Round Robin) |
| Health checks | `java.net.Socket` TCP connect + `java.util.concurrent.ScheduledExecutorService` |
| HTTP client forwarding | `java.net.HttpURLConnection` |

## What it demonstrates

- **Round Robin scheduling** — `AtomicInteger`-based, thread-safe
- **Layer 4 TCP proxy** — raw byte relay via `java.nio` channels
- **Layer 7 HTTP(S) proxy** — manual HTTP parsing with `java.io`, TLS termination
- **Path-based routing** — `/api` vs `/static` vs default pool
- **Header inspection** — `X-Forwarded-For`, `Host`, `User-Agent` forwarded
- **Active health checks** — TCP connect probes; unhealthy backends excluded
- **X-Backend-Id** — response header for distribution verification

## Verified behavior

- Round Robin: 30 requests across 3 backends → perfect `b2→b3→b1→...` rotation
- Path routing: `/api/*`, `/static/*`, default paths all return 200
- Headers forwarded: `X-Forwarded-For`, `Host` visible in backend responses
- TLS termination: HTTPS client → LB (terminates TLS) → HTTP backend

## Out of scope

- Load algorithms beyond Round Robin
- Dynamic config reload
- Production TLS (CA-signed certs, rotation)
- UDP health checks
- Async/non-blocking beyond java.nio channel relay
