#!/bin/sh
# Starts the proxy. Each parameter is one line of the filter: a pattern of a target that the proxy accepts.
set -eu
printf '%s\n' "$@" > /tmp/allowed-targets
exec tinyproxy -d -c /etc/rossumworks/tinyproxy.conf
