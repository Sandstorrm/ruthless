# Build context is the repo root, so the build can reach schema/VERSION, schema/RELEASES and dock/:
#   docker build -f server/Dockerfile .
FROM node:22-bookworm-slim AS deps
# better-sqlite3 ships prebuilt binaries; the toolchain is only a fallback and is not part of the final image.
RUN apt-get update && apt-get install -y --no-install-recommends python3 make g++ && rm -rf /var/lib/apt/lists/*
WORKDIR /repo/server
COPY server/package.json server/package-lock.json ./
RUN npm ci

# The Dock program, bundled into one JavaScript file that the Server hands out (see dock/build.mjs).
FROM node:22-bookworm-slim AS dock
WORKDIR /repo/dock
COPY dock/package.json dock/package-lock.json ./
RUN npm ci
COPY dock ./
COPY schema/VERSION schema/RELEASES /repo/schema/
RUN npm run build

FROM node:22-bookworm-slim AS build
WORKDIR /repo/server
COPY --from=deps /repo/server/node_modules ./node_modules
COPY server ./
COPY schema/VERSION schema/RELEASES /repo/schema/
# The Guard APK is a GitHub Release asset. server/apk/guard.json pins it (build code, SHA-256, URL) and this checks the download.
RUN node scripts/fetch-guard-apk.mjs
ENV NEXT_TELEMETRY_DISABLED=1
RUN npm run build

FROM node:22-bookworm-slim AS runtime
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=5377 \
    HOSTNAME=0.0.0.0 \
    RUTHLESS_DB_PATH=/data/ruthless.db \
    RUTHLESS_MIGRATIONS_DIR=/app/drizzle
COPY --from=build --chown=node:node /repo/server/.next/standalone ./
COPY --from=build --chown=node:node /repo/server/.next/static ./.next/static
COPY --from=build --chown=node:node /repo/server/drizzle ./drizzle
# Wraps Next with a plain HTTP server so the live channel (WebSocket) can be served.
COPY --from=build --chown=node:node /repo/server/live-server.js ./live-server.js
# The Guard APK (downloaded and checked in the build stage). Next's tracing can't see it, since the route reads it by path at runtime.
COPY --from=build --chown=node:node /repo/server/apk ./apk
# The Dock bundle (served at /v1/dock/dock.mjs and checked by the run and install scripts).
COPY --from=dock --chown=node:node /repo/dock/dist/dock.mjs ./dock/dock.mjs
# The Dock's drivers, each downloaded on its own by a Dock that meets a device it is for.
COPY --from=dock --chown=node:node /repo/dock/dist/drivers ./dock/drivers
# The SQLite file lives here. Mount the persistent volume at /data.
RUN mkdir /data && chown node:node /data
VOLUME /data
# Starts as root to make /data writable by node, then drops to node (see the script).
COPY server/docker-entrypoint.sh /usr/local/bin/ruthless-entrypoint
RUN chmod 755 /usr/local/bin/ruthless-entrypoint
ENTRYPOINT ["ruthless-entrypoint"]
EXPOSE 5377
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s \
  CMD node -e "fetch('http://127.0.0.1:'+process.env.PORT+'/api/health').then(r=>process.exit(r.ok?0:1),()=>process.exit(1))"
CMD ["node", "live-server.js"]
