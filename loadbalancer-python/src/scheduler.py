import threading


class RoundRobinScheduler:
    """Thread-safe Round Robin scheduler over a list of backends."""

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
