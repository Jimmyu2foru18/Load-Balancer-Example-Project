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
