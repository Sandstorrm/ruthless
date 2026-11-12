// Starts Next with a plain HTTP server so WebSocket upgrades on /v1/live and /v1/dock/live can be handled (see src/lib/live.ts and dock-live.ts).
// Used by `npm run dev`, `npm start` and the Docker image, instead of `next dev` / `next start` / the standalone server.js.
const http = require("node:http");
const path = require("node:path");

const dev = process.argv.includes("--dev");
const dir = __dirname;
process.chdir(dir);
if (!dev) {
  process.env.NODE_ENV = "production";
  // What the generated standalone server.js does: hand Next its build-time config.
  const { config } = require(path.join(dir, ".next", "required-server-files.json"));
  process.env.__NEXT_PRIVATE_STANDALONE_CONFIG = JSON.stringify(config);
}

const port = parseInt(process.env.PORT, 10) || 3000;
const hostname = process.env.HOSTNAME || "0.0.0.0";
const app = require("next")({ dev, dir, hostname, port });
const handle = app.getRequestHandler();
const nextUpgrade = () => app.getUpgradeHandler(); // Next's own websockets: the dev server's hot reload

app.prepare().then(() => {
  const server = http.createServer((req, res) => handle(req, res));
  server.on("upgrade", (req, socket, head) => {
    socket.on("error", () => socket.destroy());
    const pathname = req.url ? new URL(req.url, "http://localhost").pathname : "";
    const upgrade = pathname === "/v1/dock/live" ? globalThis.__ruthlessDockLiveUpgrade : pathname === "/v1/live" ? globalThis.__ruthlessLiveUpgrade : undefined;
    if (upgrade) upgrade(req, socket, head);
    else if (dev) nextUpgrade()(req, socket, head);
    else socket.destroy();
  });
  server.listen(port, hostname, () => console.log(`[ruthless] Listening on http://${hostname}:${port}`));
}).catch((err) => {
  console.error(err);
  process.exit(1);
});
