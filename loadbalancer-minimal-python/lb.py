import sys
import os

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from scheduler import RoundRobinScheduler


class LoadBalancer:
    def __init__(self, port, backends):
        self.port = port
        self.backends = backends
        self.scheduler = RoundRobinScheduler(backends)

    def pick_backend(self):
        return self.scheduler.next()
