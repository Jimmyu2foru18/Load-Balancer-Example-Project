import argparse
import sys
from http.client import HTTPConnection, HTTPSConnection
from urllib.parse import urlsplit
from collections import Counter


def main():
    parser = argparse.ArgumentParser(description="Load balancer test client")
    parser.add_argument("--url", required=True)
    parser.add_argument("--count", type=int, default=30)
    parser.add_argument("--insecure", action="store_true")
    args = parser.parse_args()

    parsed = urlsplit(args.url)
    scheme = parsed.scheme
    host = parsed.hostname
    port = parsed.port or (443 if scheme == "https" else 80)
    path = parsed.path or "/"

    counts = Counter()
    for i in range(args.count):
        conn = HTTPSConnection(host, port, timeout=5) if scheme == "https" else HTTPConnection(host, port, timeout=5)
        try:
            conn.request("GET", path)
            resp = conn.getresponse()
            body = resp.read().decode()
            conn.close()
            backend_id = "unknown"
            for line in body.splitlines():
                if line.startswith("Backend:"):
                    backend_id = line.split(":", 1)[1].strip()
            counts[backend_id] += 1
            print(f"[{i+1}/{args.count}] {resp.status} -> {backend_id}")
        except Exception as e:
            print(f"[{i+1}/{args.count}] ERROR: {e}")

    print("\nDistribution:")
    for backend, count in counts.most_common():
        print(f"  {backend}: {count}")


if __name__ == "__main__":
    main()
