#!/bin/sh
set -eu

export PORT="${PORT:-8080}"
export API_PROXY_URL="${API_PROXY_URL:-http://backend:8080}"
export DNS_RESOLVER="${DNS_RESOLVER:-127.0.0.11}"

case "$API_PROXY_URL" in
    http://*|https://*) ;;
    *)
        echo "API_PROXY_URL must start with http:// or https://" >&2
        exit 1
        ;;
esac

envsubst '${PORT} ${API_PROXY_URL} ${DNS_RESOLVER}' \
    < /etc/nginx/jaweb/default.conf.template \
    > /etc/nginx/conf.d/default.conf

nginx -t
