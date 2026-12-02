import socket
import threading
import time
from http.client import HTTPConnection


class HealthChecker:
    """Periodically probes backends and updates pool health state."""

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
