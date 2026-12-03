# Client certificates (mutual TLS)

nginx can require a TLS client certificate issued by your own CA in front of
smegshots. Without one, requests from the internet never reach the backend.
Password login stays as it is.

## 1. Create the CA (once, keep `ca.key` offline)

```bash
mkdir -p ~/smegshots-ca && cd ~/smegshots-ca && umask 077
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out ca.key
openssl req -x509 -new -key ca.key -sha256 -days 3650 \
  -subj "/CN=smegshots client CA" \
  -addext "basicConstraints=critical,CA:TRUE" \
  -addext "keyUsage=critical,keyCertSign,cRLSign" \
  -out ca.pem
```

## 2. One certificate per device

```bash
NAME=laptop
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$NAME.key"
openssl req -new -key "$NAME.key" -subj "/CN=$NAME" -out "$NAME.csr"
openssl x509 -req -in "$NAME.csr" -CA ca.pem -CAkey ca.key -CAcreateserial \
  -days 825 -sha256 \
  -extfile <(printf "basicConstraints=CA:FALSE\nkeyUsage=critical,digitalSignature\nextendedKeyUsage=clientAuth\n") \
  -out "$NAME.pem"
openssl pkcs12 -export -inkey "$NAME.key" -in "$NAME.pem" -certfile ca.pem \
  -name "smegshots $NAME" -out "$NAME.p12"   # add -legacy if an older device rejects it
openssl verify -CAfile ca.pem "$NAME.pem"
```

Install `NAME.p12`:

- Firefox/LibreWolf: Settings → Certificates → View Certificates → Your Certificates → Import.
  In LibreWolf set `security.default_personal_cert` to `Ask Every Time` in `about:config`.
- Chrome on Linux: `chrome://certificate-manager` → Your certificates → Import.
- Android: copy it to the phone, then Settings → Security & privacy → More security settings →
  Encryption & credentials → Install a certificate → VPN & app user certificate.
  In the smegshots app choose it under Backup → Client certificate (or on the login screen).

## 3. nginx

```bash
sudo install -m 644 ca.pem /etc/nginx/smegshots-client-ca.pem   # never copy ca.key
```

Strict (every client needs a certificate), inside the `listen 443` server block:

```nginx
ssl_client_certificate /etc/nginx/smegshots-client-ca.pem;
ssl_verify_client on;
ssl_verify_depth 1;
```

LAN exception instead (certificate required only from the internet): above the server block

```nginx
geo $smegshots_lan {
    default        0;
    192.168.0.0/16 1;
    10.0.0.0/8     1;
    172.16.0.0/12  1;
}
map "$smegshots_lan:$ssl_client_verify" $smegshots_allowed {
    default      0;
    "~^1:"       1;
    "0:SUCCESS"  1;
}
```

and inside it

```nginx
ssl_client_certificate /etc/nginx/smegshots-client-ca.pem;
ssl_verify_client optional;
ssl_verify_depth 1;
if ($smegshots_allowed = 0) { return 403; }
```

Uploads: inside the same server block allow at least the 256 MiB chunk size of the
resumable upload API (single huge requests are no longer needed):

```nginx
client_max_body_size 300m;
proxy_request_buffering off;   # keep partial chunks when a connection drops
proxy_read_timeout 300s;       # completing a multi-GB upload hashes the whole file
```

Leave the port-80 block alone so Let's Encrypt renewals keep working. Apply with
`sudo nginx -t && sudo systemctl reload nginx`.

## 4. Close the way around nginx

The certificate check happens in nginx only. The backend listens on every network
interface by default, so anyone who reaches its port (8080) directly talks to it
without a certificate. Make it listen on the machine itself only: in
`/etc/smegshots/env` set

```
SERVER_ADDRESS=127.0.0.1
```

then `sudo systemctl restart smegshots` (with `proxy_pass http://127.0.0.1:8080;`
in nginx). With Docker publish the port as `127.0.0.1:8080:8080` instead. The health
check of `deploy/deploy.sh` then has to go through nginx as well: set
`SMEGSHOTS_HEALTH_URL=https://smegshots.example.com/actuator/health` and
`SMEGSHOTS_CLIENT_CERT`/`SMEGSHOTS_CLIENT_KEY`.

Check from another machine: `curl -m 5 http://<server>:8080/actuator/health` must fail
to connect.

## 5. Check

```bash
curl -s -o /dev/null -w "%{http_code}\n" https://smegshots.example.com/                       # 400 (strict) or 403
curl -s -o /dev/null -w "%{http_code}\n" --cert laptop.pem --key laptop.key https://smegshots.example.com/   # 200
openssl s_client -connect smegshots.example.com:443 -servername smegshots.example.com </dev/null 2>/dev/null \
  | sed -n '/Acceptable client certificate CA names/,/Requested/p'   # must list CN = smegshots client CA
```

## Revoking a device

Simplest: create a new CA, reissue certificates for the remaining devices and replace
`/etc/nginx/smegshots-client-ca.pem`. For frequent revocations use a CRL with nginx's `ssl_crl`.
