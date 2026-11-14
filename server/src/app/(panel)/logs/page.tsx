import Link from "next/link";
import { FilterBar, SearchField } from "@/app/controls";
import { Dropdown } from "@/app/dropdown";
import { Icon } from "@/app/icons";
import { users } from "@/db/schema";
import { listFlags, listLogs } from "@/lib/logs";
import { LocalTime } from "@/app/local-time";
import { listApps } from "@/lib/apps";
import { describeEvent, eventLabel, EVENT_TYPES } from "@/lib/log-format";
import { deviceCards, readPrefs, requirePanel } from "@/lib/panel";
import { DataTable } from "../data-table";
import { DismissFlagsButton } from "../dismiss-flags-button";
import { PageHero } from "../page-hero";

export const dynamic = "force-dynamic";

const PAGE = 100;
const intParam = (v: string | undefined) => (v && /^\d+$/.test(v) ? Number(v) : undefined);
const first = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v) || undefined;

const LOG_COLUMNS = [
  { label: "Time", min: 130 },
  { label: "User", min: 120 },
  { label: "Event", min: 150 },
  { label: "Details", min: 200 },
];

const KINDS = {
  gap: "Entries are missing",
  bad_hash: "Hash does not match",
  bad_prev_hash: "Chain is broken",
  clock_moved_back: "Clock moved back",
} as const;

export default async function LogsPage({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  const sp = await searchParams;
  const db = await requirePanel();
  const prefs = await readPrefs();
  const labels = new Map(listApps(db).map((a) => [a.id, a.label]));
  const appName = (pkg: string) => {
    const label = labels.get(pkg);
    return !label || label === pkg ? pkg : prefs.showPackages ? `${label} (${pkg})` : label;
  };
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
      <PageHero title="Logs" tone="secondary" kind="logs">Everything the tablets report, newest first. Pick a User or an event type to narrow it down.</PageHero>
      <FilterBar method="GET">
        <Dropdown variant="outlined" label="User" name="userId" defaultValue={userId ?? ""} submitOnChange options={[{ value: "", label: "All Users" }, ...allUsers.map((u) => ({ value: u.id, label: u.name }))]} />
        <Dropdown variant="outlined" label="Device" name="deviceId" defaultValue={deviceId ?? ""} submitOnChange options={[{ value: "", label: "All devices" }, ...devices.map((d) => ({ value: d.id, label: d.name }))]} />
        <Dropdown variant="outlined" label="Event type" name="type" defaultValue={type ?? ""} submitOnChange options={[{ value: "", label: "All events" }, ...EVENT_TYPES.map((t) => ({ value: t, label: eventLabel(t) }))]} />
        <SearchField name="q" defaultValue={text ?? ""} placeholder="Search events" label="Search events" />
        <button>Search</button>
        <Link href="/logs" className="secondary">Reset</Link>
      </FilterBar>

      {flags.length > 0 && (
        <section className="alert" role="alert">
          <Icon name="alert" />
          <div>
            <strong>Log chain problems</strong>
            <p>The log chain on these devices has a gap or a break. The entries are kept, because a broken chain is worth reading. Dismissing only stops this alert; the flags and entries stay, and the dismissal is logged.</p>
            <ul>
              {flags.map((f) => (
                <li key={f.id}>
                  {names.get(f.userId) ?? "?"}: {KINDS[f.kind]} at entry {f.seq}, found <LocalTime ts={f.createdAt} />
                </li>
              ))}
            </ul>
            <div className="card-actions"><DismissFlagsButton userId={userId} deviceId={deviceId} label={userId || deviceId ? "Dismiss these" : "Dismiss all"} /></div>
          </div>
        </section>
      )}

      {shown.length > 0 && <p className="summary logs-summary">{shown.length} {shown.length === 1 ? "event" : "events"} shown{more ? ", older ones below" : ""}</p>}
      {shown.length > 0 && <DataTable className="log-table" storageKey="ruthless.logColumns" columns={LOG_COLUMNS}>
        <tbody>
          {shown.map((e) => {
            const d = describeEvent(e.type, e.data, appName);
            return (
              <tr key={`${e.deviceId}-${e.seq}`} className={d.tone === "bad" ? "tamper" : undefined}>
                <td className="nowrap"><LocalTime ts={e.ts} /></td>
                <td>{names.get(e.userId) ?? "?"}<small className="muted"> {e.deviceName}</small></td>
                <td><span className={d.tone === "bad" ? "chip bad" : d.tone === "quiet" ? "chip" : "chip info"}>{d.label}</span></td>
                <td className="log-details">
                  {d.summary}
                  {Object.keys(e.data).length > 0 && <details className="raw"><summary>Raw</summary><code>{JSON.stringify(e.data)}</code></details>}
                </td>
              </tr>
            );
          })}
        </tbody>
      </DataTable>}
      {shown.length === 0 && <div className="empty"><strong>No events match</strong><span>Try a different User, device or search.</span></div>}
      {more && <p><Link href={nextHref} className="secondary">Older events</Link></p>}
    </>
  );
}
