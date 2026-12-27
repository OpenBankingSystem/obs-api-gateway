#!/usr/bin/env sh
set -eu
umask 077

gateway_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
certificate_directory=${1:-"$gateway_root/.local/tls"}
if [ "$#" -gt 1 ]; then
    printf '%s\n' 'Usage: scripts/dev-certificates.sh [output-directory]' >&2
    exit 1
fi
command -v openssl >/dev/null 2>&1 || {
    printf '%s\n' 'OpenSSL is required.' >&2
    exit 1
}

mkdir -p "$certificate_directory"
chmod 700 "$certificate_directory"
generation_lock="$certificate_directory/.generation-lock"
if ! mkdir "$generation_lock" 2>/dev/null; then
    printf '%s\n' 'Certificate generation is already running, or a stale generation lock exists.' >&2
    exit 1
fi
generation_directory=
cleanup() {
    if [ -n "$generation_directory" ]; then
        rm -rf "$generation_directory"
    fi
    rmdir "$generation_lock"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

for material in ca.crt ca.key server.crt server.key; do
    if [ -e "$certificate_directory/$material" ] || [ -L "$certificate_directory/$material" ]; then
        printf 'Refusing to overwrite existing TLS material: %s\n' "$certificate_directory/$material" >&2
        exit 1
    fi
done
generation_directory=$(mktemp -d "$certificate_directory/.generate.XXXXXX")
cat > "$generation_directory/ca.cnf" <<'EOF'
[req]
prompt = no
distinguished_name = dn
x509_extensions = ca
[dn]
CN = OBS API Gateway Development CA
[ca]
basicConstraints = critical, CA:TRUE, pathlen:0
keyUsage = critical, keyCertSign, cRLSign
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid:always
EOF
cat > "$generation_directory/server.cnf" <<'EOF'
[req]
prompt = no
distinguished_name = dn
req_extensions = server
[dn]
CN = localhost
[server]
basicConstraints = critical, CA:FALSE
keyUsage = critical, digitalSignature, keyEncipherment
extendedKeyUsage = serverAuth
subjectKeyIdentifier = hash
subjectAltName = @names
[names]
DNS.1 = localhost
IP.1 = 127.0.0.1
IP.2 = ::1
EOF

openssl req -x509 -newkey rsa:3072 -nodes -sha256 -days 7 \
    -config "$generation_directory/ca.cnf" \
    -keyout "$generation_directory/ca.key" -out "$generation_directory/ca.crt" 2>/dev/null
openssl req -new -newkey rsa:3072 -nodes -sha256 \
    -config "$generation_directory/server.cnf" \
    -keyout "$generation_directory/server.key" -out "$generation_directory/server.csr" 2>/dev/null
openssl x509 -req -sha256 -days 7 \
    -in "$generation_directory/server.csr" \
    -CA "$generation_directory/ca.crt" -CAkey "$generation_directory/ca.key" \
    -CAcreateserial -extfile "$generation_directory/server.cnf" -extensions server \
    -out "$generation_directory/server.crt"
openssl verify -CAfile "$generation_directory/ca.crt" "$generation_directory/server.crt"
for material in ca.crt ca.key server.crt server.key; do
    mv "$generation_directory/$material" "$certificate_directory/$material"
done
printf 'Development-only TLS materials created in %s; valid for 7 days.\n' "$certificate_directory"
