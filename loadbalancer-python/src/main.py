import argparse
import sys
import os

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from src.l4_proxy import L4Proxy, L4Handler
from src.l7_proxy import L7Proxy, L7Handler
from src.pool import BackendPool
from src.health import HealthChecker
from src.routing import PathRouter


def parse_backends(s):
    result = []
    for item in s.split(","):
        item = item.strip()
        if not item:
            continue
        host, port = item.rsplit(":", 1)
        result.append((host, int(port)))
    return result


def main():
    parser = argparse.ArgumentParser(description="Simple Layer 4 / Layer 7 Load Balancer")
    parser.add_argument("--mode", choices=["l4", "l7"], required=True)
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("--backends", required=True, help="comma-separated host:port list")
    parser.add_argument("--cert", default=None)
    parser.add_argument("--key", default=None)
    parser.add_argument("--health-interval", type=int, default=5)
    args = parser.parse_args()

    backends = parse_backends(args.backends)
    pool = BackendPool("default", backends)
    pools = {"default": pool}
    router = PathRouter({}, default_pool="default")

    checker = HealthChecker([pool], interval=args.health_interval)
    checker.start()

    if args.mode == "l4":
        server = L4Proxy(("0.0.0.0", args.port), L4Handler, pool)
        print(f"[L4] Listening on :{args.port}, backends={backends}")
    else:
        server = L7Proxy(("0.0.0.0", args.port), L7Handler, router, pools, args.cert, args.key)
        scheme = "https" if args.cert else "http"
        print(f"[L7] Listening on :{args.port} ({scheme}), backends={backends}")

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        checker.stop()
        server.server_close()


if __name__ == "__main__":
    main()
