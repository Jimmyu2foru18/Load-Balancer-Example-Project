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
