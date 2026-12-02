import sys
import os
import threading
import socket
import socketserver

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from lb import LoadBalancer


BACKENDS = [("localhost", 8081), ("localhost", 8082), ("localhost", 8083), ("localhost", 8084)]
LB_PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 9000

lb = LoadBalancer(LB_PORT, BACKENDS)


class ProxyHandler(socketserver.BaseRequestHandler):
    def handle(self):
        backend = lb.pick_backend()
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


server = socketserver.ThreadingTCPServer(("0.0.0.0", LB_PORT), ProxyHandler)
server.daemon_threads = True
server.allow_reuse_address = True
print(f"[LB] Listening on :{LB_PORT}, backends={BACKENDS}")
server.serve_forever()
