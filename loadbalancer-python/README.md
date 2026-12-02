# Python Load Balancer (stdlib-only)

## Requirements
- Python 3.11+

## Setup
Generate a self-signed TLS certificate (for L7 HTTPS mode):
```powershell
openssl req -x509 -newkey rsa:2048 -keyout certs\server.key -out certs\server.crt -days 365 -nodes -subj "/CN=localhost"
```

## Start backends (3 instances)
In separate terminals:
```powershell
python backends\http_backend.py 8081 backend-1
python backends\http_backend.py 8082 backend-2
python backends\http_backend.py 8083 backend-3
```

## Run L7 (HTTP/HTTPS) load balancer
```powershell
# HTTP
python src\main.py --mode l7 --port 8080 --backends localhost:8081,localhost:8082,localhost:8083

# HTTPS (TLS termination)
python src\main.py --mode l7 --port 8443 --backends localhost:8081,localhost:8082,localhost:8083 --cert certs\server.crt --key certs\server.key
```

## Run L4 (TCP) load balancer
```powershell
python src\main.py --mode l4 --port 9000 --backends localhost:8081,localhost:8082,localhost:8083
```

## Test client
```powershell
# L7 Round Robin distribution
python client\load_client.py --url http://localhost:8080/api/test --count 30

# L7 with path routing
python client\load_client.py --url http://localhost:8080/api/users --count 10
python client\load_client.py --url http://localhost:8080/static/css/style.css --count 10

# HTTPS (insecure self-signed)
python client\load_client.py --url https://localhost:8443/api/test --count 30 --insecure
```

## Run tests
```powershell
python -m unittest discover -s tests -v
```

## What it demonstrates
- Round Robin scheduling (thread-safe)
- Layer 4 TCP proxy (raw byte relay)
- Layer 7 HTTP(S) proxy with TLS termination
- Path-based routing (`/api` vs `/static`)
- Header inspection (`X-Forwarded-For`, `Host`, `User-Agent`)
- Active health checks (TCP connect)
- X-Backend-Id header for distribution verification
