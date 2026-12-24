#!/bin/sh
# Runs when the container starts, so one image serves every environment.
set -eu
case "${GOOGLE_MAPS_API_KEY:-}" in
  *[!A-Za-z0-9_-]*) echo "GOOGLE_MAPS_API_KEY has characters that no key has" >&2; exit 1 ;;
esac
echo "window.SHOP_CONFIG = { googleMapsApiKey: '${GOOGLE_MAPS_API_KEY:-}' };" > /usr/share/nginx/html/config.js
