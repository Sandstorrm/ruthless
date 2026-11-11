import Link from "next/link";
import { eq } from "drizzle-orm";
import { users } from "@/db/schema";
import { listFlags, listLogs } from "@/lib/logs";
import { deviceCards, requirePanel } from "@/lib/panel";

export const dynamic = "force-dynamic";

const PAGE = 100;
const intParam = (v: string | undefined) => (v && /^\d+$/.test(v) ? Number(v) : undefined);
const first = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v) || undefined;

const KINDS = {
  gap: "Entries are missing",
  bad_hash: "Hash does not match",
  bad_prev_hash: "Chain is broken",
  clock_moved_back: "Clock moved back",
} as const;

export default async function LogsPage({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  const sp = await searchParams;
  const db = await requirePanel();
  const userId = first(sp.userId);
  const deviceId = first(sp.deviceId);
  const type = first(sp.type);
  const text = first(sp.q);
  const before = intParam(first(sp.before));

  const allUsers = db.select().from(users).orderBy(users.name).all();
  const names = new Map(allUsers.map((u) => [u.id, u.name]));
  const devices = deviceCards(db, userId);
  const entries = listLogs(db, { userId, deviceId, type, text, before, limit: PAGE + 1 });
  const more = entries.length > PAGE;
  const shown = entries.slice(0, PAGE);
  const flags = listFlags(db, { userId, deviceId, limit: 50 });

  const keep = { userId, deviceId, type, q: text };
  const nextHref = `/logs?${new URLSearchParams(Object.entries({ ...keep, before: String(shown.at(-1)?.ts) }).filter((e): e is [string, string] => !!e[1]))}`;

  return (
    <>
      <h1>Logs</h1>
      <form className="filters" method="GET">
        <select name="userId" defaultValue={userId ?? ""}>
          <option value="">All Users</option>
          {allUsers.map((u) => <option key={u.id} value={u.id}>{u.name}</option>)}
        </select>
        <select name="deviceId" defaultValue={deviceId ?? ""}>
          <option value="">All devices</option>
          {devices.map((d) => <option key={d.id} value={d.id}>{d.name}</option>)}
        </select>
        <select name="type" defaultValue={type ?? ""}>
          <option value="">All events</option>
          {["tamper", "app_usage", "app_installed", "app_removed", "screen_on", "screen_off", "charging_start", "charging_stop", "network_changed", "policy_applied", "boot", "heartbeat"].map((t) => <option key={t} value={t}>{t}</option>)}
        </select>
        <input type="search" name="q" defaultValue={text ?? ""} placeholder="Search events" />
        <button>Search</button>
        <Link href="/logs" className="secondary">Reset</Link>
      </form>

      {flags.length > 0 && (
        <section className="alert">
          <strong>Log chain problems</strong>
          <p className="muted">The log chain on these devices has a gap or a break. The entries are kept, because a broken chain is worth reading.</p>
          <ul>
            {flags.map((f) => (
              <li key={f.id}>
                {names.get(f.userId) ?? "?"}: {KINDS[f.kind]} at entry {f.seq}, found {new Date(f.createdAt).toLocaleString()}
              </li>
            ))}
          </ul>
        </section>
      )}

      <table>
        <thead><tr><th>Time</th><th>User</th><th>Event</th><th>Details</th></tr></thead>
        <tbody>
          {shown.map((e) => (
            <tr key={`${e.deviceId}-${e.seq}`} className={e.type === "tamper" ? "tamper" : undefined}>
              <td className="nowrap">{new Date(e.ts).toLocaleString()}</td>
              <td>{names.get(e.userId) ?? "?"}<small className="muted"> {e.deviceName}</small></td>
              <td>{e.type}</td>
              <td><code>{Object.keys(e.data).length ? JSON.stringify(e.data) : ""}</code></td>
            </tr>
          ))}
        </tbody>
      </table>
      {shown.length === 0 && <p className="muted">No events match.</p>}
      {more && <p><Link href={nextHref}>Older events</Link></p>}
    </>
  );
}
