#!/bin/sh
# The container starts as root only to make /data writable by the node user: a folder made by Docker on the host, or by hand,
# is usually owned by root, and a bind mount hides the ownership the image gave /data. Then it runs the server as node.
# Started as another user (docker run --user, or user: in compose), it just runs as that user.
set -e
if [ "$(id -u)" = "0" ]; then
  if [ "$(stat -c %u /data)" != "$(id -u node)" ]; then
    chown -R node:node /data || echo "Could not make /data writable for the node user; the Server may not be able to save its data." >&2
  fi
  export HOME=/home/node
  exec setpriv --reuid=node --regid=node --init-groups "$@"
fi
exec "$@"
