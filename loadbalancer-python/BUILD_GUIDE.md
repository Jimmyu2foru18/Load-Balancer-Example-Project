# Python Load Balancer — Step-by-Step Build Guide

This is a notebook-style walkthrough. Complete each step in order, then verify before moving on.

**Folder:** `loadbalancer-python/`
**Language:** Python 3.11+, stdlib only

---

## Step 0 — Scaffold the project

Create the folder structure:

```
loadbalancer-python/
├── src/
├── backends/
├── client/
├── certs/
└── tests/
```

Create `src/__init__.py` (empty) and `tests/__init__.py` (empty).

**Verify:** `ls src tests backends client certs` shows all folders.

---

## Step 1 — Round Robin scheduler

Goal: a thread-safe scheduler that cycles through backends in order.

Create `src/scheduler.py`:

```python
import threading


class RoundRobinScheduler:
    def __init__(self, backends):
        self.backends = list(backends)
        self._index = 0
        self._lock = threading.Lock()

    def next(self):
        with self._lock:
            if not self.backends:
                return None
            backend = self.backends[self._index % len(self.backends)]
            self._index += 1
            return backend

    def size(self):
        with self._lock:
            return len(self.backends)
```

**Verify:** run a quick check:

```python
from src.scheduler import RoundRobinScheduler
s = RoundRobinScheduler(["b1", "b2", "b3"])
print([s.next() for _ in range(6)])
# Expected: ['b1', 'b2', 'b3', 'b1', 'b2', 'b3']
```

---

## Step 2 — Backend pool

Goal: hold backends, track which are healthy, and pick one via the scheduler.

Create `src/pool.py`:

```python
from .scheduler import RoundRobinScheduler


class BackendPool:
    def __init__(self, name, backends, scheduler_cls=RoundRobinScheduler):
        self.name = name
        self.backends = list(backends)
        self.healthy = set(b for b in self.backends)
        self._scheduler_cls = scheduler_cls
        self.scheduler = scheduler_cls(list(self.healthy))
        self._last_healthy = set(self.healthy)

    def pick(self):
        healthy = list(self.healthy)
        if not healthy:
            return None
        if set(healthy) != self._last_healthy:
            self.scheduler = self._scheduler_cls(healthy)
            self._last_healthy = set(healthy)
        return self.scheduler.next()

    def mark_healthy(self, backend):
        self.healthy.add(backend)

    def mark_unhealthy(self, backend):
        self.healthy.discard(backend)

    def is_healthy(self, backend):
        return backend in self.healthy

    def size(self):
        return len(self.healthy)
```

**Verify:**

```python
from src.pool import BackendPool
p = BackendPool("default", [("localhost", 8081), ("localhost", 8082)])
print(p.pick())   # ('localhost', 8081)
print(p.pick())   # ('localhost', 8082)
print(p.pick())   # ('localhost', 8081)
```

---

## Step 3 — Path router

Goal: map URL paths to pool names (`/api` -> api pool, `/static` -> static pool).

Create `src/routing.py`:

```python
class PathRouter:
    def __init__(self, routes=None, default_pool="default"):
        self.routes = dict(routes or {})
        self.default_pool = default_pool

    def route(self, path):
        for prefix, pool_name in self.routes.items():
            if path.startswith(prefix):
                return pool_name
        return self.default_pool
```

**Verify:**

```python
from src.routing import PathRouter
r = PathRouter({"/api": "api", "/static": "static"}, default_pool="default")
print(r.route("/api/users"))   # api
print(r.route("/static/css/a.css"))  # static
print(r.route("/other"))       # default
```

---

## Step 4 — Health checker

Goal: periodically TCP-connect to each backend; mark healthy/unhealthy.

Create `src/health.py`:

```python
import socket
import threading
import time


class HealthChecker:
    def __init__(self, pools, interval=5, timeout=2):
        self.pools = pools
        self.interval = interval
        self.timeout = timeout
        self._stop = threading.Event()
        self._thread = None

    def start(self):
        self._thread = threading.Thread(target=self._loop, daemon=True)
        self._thread.start()

    def stop(self):
        self._stop.set()
        if self._thread:
            self._thread.join(timeout=5)

    def _loop(self):
        while not self._stop.wait(self.interval):
            for pool in self.pools:
                for backend in list(pool.backends):
                    self._probe(pool, backend)

    def _probe(self, pool, backend):
        host, port = backend
        healthy = False
        try:
            sock = socket.create_connection((host, port), timeout=self.timeout)
            sock.close()
            healthy = True
        except OSError:
            healthy = False
        if healthy:
            pool.mark_healthy(backend)
        else:
            pool.mark_unhealthy(backend)
```

**Verify:** start one backend on a port, run the checker, confirm it marks it healthy; stop the backend, wait one interval, confirm it marks it unhealthy.

---

## Step 5 — Simulated backend server

Goal: an HTTP backend that echoes `X-Backend-Id`, path, method, and headers so we can verify which backend served a request.

Create `backends/http_backend.py`:

```python
import sys
import os
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class BackendHandler(BaseHTTPRequestHandler):
    backend_id = os.environ.get("BACKEND_ID", "unknown")

    def _respond(self):
        body = (
            f"Backend: {self.backend_id}\n"
            f"Path: {self.path}\n"
            f"Method: {self.command}\n"
            f"Host: {self.headers.get('Host', '')}\n"
            f"X-Forwarded-For: {self.headers.get('X-Forwarded-For', '')}\n"
        ).encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Backend-Id", self.backend_id)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self._respond()

    def do_POST(self):
        self._respond()

    def log_message(self, fmt, *args):
        pass


def run(port, backend_id):
    os.environ["BACKEND_ID"] = backend_id
    BackendHandler.backend_id = backend_id
    server = ThreadingHTTPServer(("0.0.0.0", port), BackendHandler)
    print(f"[backend] {backend_id} on :{port}")
    server.serve_forever()


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8081
    backend_id = sys.argv[2] if len(sys.argv) > 2 else f"backend-{port}"
    run(port, backend_id)
```

**Verify:** run `python backends/http_backend.py 8081 backend-1`, then `curl http://localhost:8081/test` — should return 200 with `Backend: backend-1`.

---

## Step 6 — Layer 4 TCP proxy

Goal: accept raw TCP connections, pick a backend via Round Robin, relay bytes both directions.

Create `src/l4_proxy.py`:

```python
import socket
import threading
import socketserver


class L4Proxy(socketserver.ThreadingMixIn, socketserver.TCPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address, handler_cls, pool):
        self.pool = pool
        super().__init__(server_address, handler_cls)


class L4Handler(socketserver.BaseRequestHandler):
    def handle(self):
        backend = self.server.pool.pick()
        if backend is None:
            self.request.close()
            return
        try:
            upstream = socket.create_connection(backend, timeout=5)
        except OSError:
            self.request.close()
            return

        def relay(src, dst):
            try:
                while True:
                    data = src.recv(65536)
                    if not data:
                        break
                    dst.sendall(data)
            except OSError:
                pass
            finally:
                try:
                    dst.shutdown(socket.SHUT_RDWR)
                except OSError:
                    pass
                dst.close()

        t1 = threading.Thread(target=relay, args=(self.request, upstream), daemon=True)
        t2 = threading.Thread(target=relay, args=(upstream, self.request), daemon=True)
        t1.start()
        t2.start()
        t1.join()
        t2.join()
```

**Verify:** start backends on 8081–8083, start L4 proxy on 9000, `nc -vz localhost 9000` then send bytes — they should reach a backend.

---

## Step 7 — Layer 7 HTTP(S) proxy

Goal: parse HTTP requests, route by path, forward to a backend, return the response; support TLS termination.

Create `src/l7_proxy.py`:

```python
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import ssl


class L7Handler(BaseHTTPRequestHandler):
    server_version = "SimpleLB/1.0"

    def _forward(self):
        router = self.server.router
        pools = self.server.pools
        pool_name = router.route(self.path)
        pool = pools[pool_name]
        backend = pool.pick()
        if backend is None:
            self.send_response(503)
            self.send_header("Content-Type", "text/plain")
            self.end_headers()
            self.wfile.write(b"503 No healthy backend\n")
            return

        host, port = backend
        conn = http.client.HTTPConnection(host, port, timeout=5)
        try:
            headers = dict(self.headers)
            headers["X-Forwarded-For"] = self.client_address[0]
            method = self.command
            body = self.rfile.read(int(self.headers.get("Content-Length", 0))) if "Content-Length" in self.headers else None
            conn.request(method, self.path, body=body, headers=headers)
            resp = conn.getresponse()
            resp_body = resp.read()
        except Exception:
            pool.mark_unhealthy(backend)
            self.send_response(502)
            self.send_header("Content-Type", "text/plain")
            self.end_headers()
            self.wfile.write(b"502 Bad Gateway\n")
            return
        finally:
            conn.close()

        self.send_response(resp.status)
        for key, val in resp.getheaders():
            if key.lower() not in ("connection", "transfer-encoding"):
                self.send_header(key, val)
        self.end_headers()
        self.wfile.write(resp_body)

    def do_GET(self):
        self._forward()

    def do_POST(self):
        self._forward()

    def log_message(self, fmt, *args):
        pass


class L7Proxy(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address, handler_cls, router, pools, cert_file=None, key_file=None):
        self.router = router
        self.pools = pools
        super().__init__(server_address, handler_cls)
        if cert_file and key_file:
            ctx = ssl.create_default_context(ssl.Purpose.CLIENT_AUTH)
            ctx.load_cert_chain(certfile=cert_file, keyfile=key_file)
            self.socket = ctx.wrap_socket(self.socket, server_side=True)
```

**Verify:** start backends + L7 proxy on 8080 (HTTP), `curl http://localhost:8080/api/test` — returns 200 with `X-Backend-Id`.

---

## Step 8 — TLS helpers

Goal: load a self-signed cert/key for HTTPS termination.

Create `src/tls.py`:

```python
import ssl


def make_server_context(cert_file, key_file):
    ctx = ssl.create_default_context(ssl.Purpose.CLIENT_AUTH)
    ctx.load_cert_chain(certfile=cert_file, keyfile=key_file)
    return ctx


def wrap_client_socket(sock):
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    return ctx.wrap_socket(sock, server_hostname="localhost")
```

**Verify:** generate a cert:

```powershell
openssl req -x509 -newkey rsa:2048 -keyout certs/server.key -out certs/server.crt -days 365 -nodes -subj "/CN=localhost"
```

Then start L7 with `--cert certs/server.crt --key certs/server.key` and `curl -k https://localhost:8443/api/test` — should work.

---

## Step 9 — Main entry point

Goal: CLI that wires backends, pools, health checker, and proxy together.

Create `src/main.py`:

```python
import argparse
import sys
import os

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from src.l4_proxy import L4Proxy, L4Handler
from src.l7_proxy import L7Proxy, L7Handler
from src.pool import BackendPool
from src.health import HealthChecker
from src.routing import PathRouter


def parse_backends(s):
    result = []
    for item in s.split(","):
        item = item.strip()
        if not item:
            continue
        host, port = item.rsplit(":", 1)
        result.append((host, int(port)))
    return result


def main():
    parser = argparse.ArgumentParser(description="Simple Layer 4 / Layer 7 Load Balancer")
    parser.add_argument("--mode", choices=["l4", "l7"], required=True)
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("--backends", required=True, help="comma-separated host:port list")
    parser.add_argument("--cert", default=None)
    parser.add_argument("--key", default=None)
    parser.add_argument("--health-interval", type=int, default=5)
    args = parser.parse_args()

    backends = parse_backends(args.backends)
    pool = BackendPool("default", backends)
    pools = {"default": pool}
    router = PathRouter({}, default_pool="default")

    checker = HealthChecker([pool], interval=args.health_interval)
    checker.start()

    if args.mode == "l4":
        server = L4Proxy(("0.0.0.0", args.port), L4Handler, pool)
        print(f"[L4] Listening on :{args.port}, backends={backends}")
    else:
        server = L7Proxy(("0.0.0.0", args.port), L7Handler, router, pools, args.cert, args.key)
        scheme = "https" if args.cert else "http"
        print(f"[L7] Listening on :{args.port} ({scheme}), backends={backends}")

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        checker.stop()
        server.server_close()


if __name__ == "__main__":
    main()
```

**Verify:** run all three backends, then `python src/main.py --mode l7 --port 8080 --backends localhost:8081,localhost:8082,localhost:8083`, then `curl http://localhost:8080/api/test`.

---

## Step 10 — Load client

Goal: send repeated requests and tally which backend served each, to verify Round Robin distribution.

Create `client/load_client.py`:

```python
import argparse
import sys
from http.client import HTTPConnection, HTTPSConnection
from urllib.parse import urlsplit
from collections import Counter


def main():
    parser = argparse.ArgumentParser(description="Load balancer test client")
    parser.add_argument("--url", required=True)
    parser.add_argument("--count", type=int, default=30)
    parser.add_argument("--insecure", action="store_true")
    args = parser.parse_args()

    parsed = urlsplit(args.url)
    scheme = parsed.scheme
    host = parsed.hostname
    port = parsed.port or (443 if scheme == "https" else 80)
    path = parsed.path or "/"

    counts = Counter()
    for i in range(args.count):
        conn = HTTPSConnection(host, port, timeout=5) if scheme == "https" else HTTPConnection(host, port, timeout=5)
        try:
            conn.request("GET", path)
            resp = conn.getresponse()
            body = resp.read().decode()
            conn.close()
            backend_id = "unknown"
            for line in body.splitlines():
                if line.startswith("Backend:"):
                    backend_id = line.split(":", 1)[1].strip()
            counts[backend_id] += 1
            print(f"[{i+1}/{args.count}] {resp.status} -> {backend_id}")
        except Exception as e:
            print(f"[{i+1}/{args.count}] ERROR: {e}")

    print("\nDistribution:")
    for backend, count in counts.most_common():
        print(f"  {backend}: {count}")


if __name__ == "__main__":
    main()
```

**Verify:** `python client/load_client.py --url http://localhost:8080/api/test --count 30` — should show roughly even counts across backends.

---

## Step 11 — Path routing demo

Goal: prove `/api` and `/static` go to different pools.

Update `src/main.py` to configure pools:

```python
router = PathRouter({"/api": "api", "/static": "static"}, default_pool="default")
pools = {
    "default": BackendPool("default", backends),
    "api": BackendPool("api", backends),
    "static": BackendPool("static", backends),
}
pool_list = list(pools.values())
checker = HealthChecker(pool_list, interval=args.health_interval)
```

And pass `pools` to `L7Proxy` instead of `{"default": pool}`.

**Verify:**
- `curl http://localhost:8080/api/users` -> api-pool backend
- `curl http://localhost:8080/static/css/style.css` -> static-pool backend
- `curl http://localhost:8080/other` -> default-pool backend

---

## Step 12 — Tests

Goal: automated checks for scheduler and router.

Create `tests/test_scheduler.py`:

```python
import unittest
import sys, os
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))
from scheduler import RoundRobinScheduler
from collections import Counter


class TestRoundRobin(unittest.TestCase):
    def test_distribution(self):
        sched = RoundRobinScheduler(["b1", "b2", "b3"])
        results = [sched.next() for _ in range(300)]
        c = Counter(results)
        self.assertEqual(c["b1"], 100)
        self.assertEqual(c["b2"], 100)
        self.assertEqual(c["b3"], 100)

    def test_empty(self):
        sched = RoundRobinScheduler([])
        self.assertIsNone(sched.next())


if __name__ == "__main__":
    unittest.main()
```

Create `tests/test_l7_routing.py`:

```python
import unittest
import sys, os
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))
from routing import PathRouter


class TestPathRouter(unittest.TestCase):
    def test_api_route(self):
        router = PathRouter({"/api": "api", "/static": "static"}, default_pool="default")
        self.assertEqual(router.route("/api/users"), "api")

    def test_static_route(self):
        router = PathRouter({"/api": "api", "/static": "static"}, default_pool="default")
        self.assertEqual(router.route("/static/css/style.css"), "static")

    def test_default_route(self):
        router = PathRouter({"/api": "api", "/static": "static"}, default_pool="default")
        self.assertEqual(router.route("/other"), "default")
        self.assertEqual(router.route("/"), "default")


if __name__ == "__main__":
    unittest.main()
```

**Verify:** `python -m unittest discover -s tests -v` — all tests pass.

---

## Step 13 — Health check failover demo

Goal: stop a backend; confirm LB stops routing to it within one health interval; restart it; confirm it rejoins.

**Verify:**
1. Start 3 backends + LB + health checker.
2. Send ~10 requests; confirm all 3 backends get traffic.
3. Kill one backend (`Ctrl+C` or `taskkill`).
4. Wait > health interval (5s), send ~10 requests; confirm the dead backend gets none.
5. Restart the dead backend; wait > health interval; confirm it gets traffic again.

---

## Complete run commands

```powershell
# Generate TLS cert (for HTTPS mode)
openssl req -x509 -newkey rsa:2048 -keyout certs\server.key -out certs\server.crt -days 365 -nodes -subj "/CN=localhost"

# Terminal 1-3: backends
python backends\http_backend.py 8081 backend-1
python backends\http_backend.py 8082 backend-2
python backends\http_backend.py 8083 backend-3

# Terminal 4: L7 HTTP load balancer
python src\main.py --mode l7 --port 8080 --backends localhost:8081,localhost:8082,localhost:8083

# Terminal 5: distribution test
python client\load_client.py --url http://localhost:8080/api/test --count 30

# Tests
python -m unittest discover -s tests -v
```
