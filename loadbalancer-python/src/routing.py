class PathRouter:
    """Maps request paths to backend pool names."""

    def __init__(self, routes=None, default_pool="default"):
        self.routes = dict(routes or {})
        self.default_pool = default_pool

    def route(self, path):
        for prefix, pool_name in self.routes.items():
            if path.startswith(prefix):
                return pool_name
        return self.default_pool
