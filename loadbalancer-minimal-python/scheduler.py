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
