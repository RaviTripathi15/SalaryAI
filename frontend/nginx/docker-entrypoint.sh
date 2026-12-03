#!/bin/sh
set -eu

: "${BACKEND_ORIGIN:?BACKEND_ORIGIN is required}"

# Accept a single trailing slash and normalize it away. Any other path,
# query, fragment, or credentials would change how proxy_pass rewrites the
# /api/ prefix, so reject them before generating the nginx configuration.
case "$BACKEND_ORIGIN" in
    */) BACKEND_ORIGIN=${BACKEND_ORIGIN%/} ;;
esac

case "$BACKEND_ORIGIN" in
    http://*) origin=${BACKEND_ORIGIN#http://} ;;
    https://*) origin=${BACKEND_ORIGIN#https://} ;;
    *)
        echo "BACKEND_ORIGIN must be an http(s) URL" >&2
        exit 1
        ;;
esac

if ! printf '%s' "$origin" | grep -Eq '^([A-Za-z0-9._:%-]+|\[[0-9A-Fa-f:.%A-Za-z]+\](:[0-9]+)?)$'; then
    echo "BACKEND_ORIGIN must be an origin with no path, query, fragment, or credentials" >&2
    exit 1
fi

envsubst '${BACKEND_ORIGIN}' \
    < /etc/nginx/templates/default.conf.template \
    > /tmp/default.conf

exec nginx -g 'daemon off;'
