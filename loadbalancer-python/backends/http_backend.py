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
