import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from lb import LoadBalancer


BACKEND_ID = os.environ.get("BACKEND_ID", "unknown")
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8081
BACKEND_ID = sys.argv[2] if len(sys.argv) > 2 else f"backend-{PORT}"


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        body = f"Backend: {BACKEND_ID}\nPath: {self.path}\n".encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Backend-Id", BACKEND_ID)
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        pass


if __name__ == "__main__":
    server = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    print(f"[backend] {BACKEND_ID} on :{PORT}")
    server.serve_forever()
