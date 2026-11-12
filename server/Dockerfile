# Build context is the repo root, so the build can reach schema/VERSION:
#   docker build -f server/Dockerfile .
FROM node:22-bookworm-slim AS deps
# better-sqlite3 ships prebuilt binaries; the toolchain is only a fallback and is not part of the final image.
RUN apt-get update && apt-get install -y --no-install-recommends python3 make g++ && rm -rf /var/lib/apt/lists/*
WORKDIR /repo/server
COPY server/package.json server/package-lock.json ./
RUN npm ci

FROM node:22-bookworm-slim AS build
WORKDIR /repo/server
COPY --from=deps /repo/server/node_modules ./node_modules
COPY server ./
COPY schema/VERSION /repo/schema/VERSION
ENV NEXT_TELEMETRY_DISABLED=1
RUN npm run build

FROM node:22-bookworm-slim AS runtime
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0 \
    RUTHLESS_DB_PATH=/data/ruthless.db \
    RUTHLESS_MIGRATIONS_DIR=/app/drizzle
COPY --from=build --chown=node:node /repo/server/.next/standalone ./
COPY --from=build --chown=node:node /repo/server/.next/static ./.next/static
COPY --from=build --chown=node:node /repo/server/drizzle ./drizzle
# Wraps Next with a plain HTTP server so the live channel (WebSocket) can be served.
COPY --from=build --chown=node:node /repo/server/live-server.js ./live-server.js
# The Guard APK, built on the dev machine and committed. Next's tracing can't see it, since the route reads it by path at runtime.
COPY --from=build --chown=node:node /repo/server/apk ./apk
# The SQLite file lives here. Mount the persistent volume at /data.
RUN mkdir /data && chown node:node /data
VOLUME /data
USER node
EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s \
  CMD node -e "fetch('http://127.0.0.1:3000/api/health').then(r=>process.exit(r.ok?0:1),()=>process.exit(1))"
CMD ["node", "live-server.js"]
