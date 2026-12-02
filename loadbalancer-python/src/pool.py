from .scheduler import RoundRobinScheduler


class BackendPool:
    """Holds backends and their health state; delegates selection to a scheduler."""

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
