import Link from "next/link";
import { FilterBar, SearchField } from "@/app/controls";
import { Dropdown } from "@/app/dropdown";
import { EmptyState } from "@/app/empty-state";
import { Icon } from "@/app/icons";
import { devices as deviceRows, users } from "@/db/schema";
import { eq } from "drizzle-orm";
import { listFlagGroups, listLogs, logCursor, parseLogCursor } from "@/lib/logs";
import { LocalTime } from "@/app/local-time";
import { listApps } from "@/lib/apps";
import { describeEvent, eventLabel, EVENT_TYPES } from "@/lib/log-format";
import { deviceCards, readPrefs, requirePanel } from "@/lib/panel";
import { DataTable } from "../data-table";
import { DismissFlagsButton } from "../dismiss-flags-button";
import { PageHero } from "../page-hero";

export const metadata = { title: "Logs" };
export const dynamic = "force-dynamic";

const PAGE = 100;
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
  const requestedDevice = first(sp.deviceId);
  const type = first(sp.type);
  const text = first(sp.q);
  const cursor = parseLogCursor(first(sp.cursor));

  // A device of another User (the User filter changed, or an old link) would show nothing under a Device box that cannot say so; drop it.
  const deviceId = requestedDevice && userId && db.select({ userId: deviceRows.userId }).from(deviceRows).where(eq(deviceRows.id, requestedDevice)).get()?.userId !== userId ? undefined : requestedDevice;

  const allUsers = db.select().from(users).orderBy(users.name).all();
  const names = new Map(allUsers.map((u) => [u.id, u.name]));
  const devices = deviceCards(db, userId);
  const entries = listLogs(db, { userId, deviceId, type, text, cursor, limit: PAGE + 1 });
  const more = entries.length > PAGE;
  const shown = entries.slice(0, PAGE);
  const flagGroups = listFlagGroups(db, { userId, deviceId });
  const flagTotal = flagGroups.reduce((n, g) => n + g.count, 0);

  const keep = { userId, deviceId, type, q: text };
  const last = shown.at(-1);
  const nextHref = `/logs?${new URLSearchParams(Object.entries({ ...keep, cursor: last && logCursor(last) }).filter((e): e is [string, string] => !!e[1]))}`;

  return (
    <>
      <PageHero title="Logs" tone="secondary" kind="logs">Everything the tablets report, newest first. Pick a User or an event type to narrow it down.</PageHero>
      <FilterBar method="GET">
        <Dropdown variant="outlined" label="User" name="userId" defaultValue={userId ?? ""} submitOnChange clears={["deviceId"]} options={[{ value: "", label: "All Users" }, ...allUsers.map((u) => ({ value: u.id, label: u.name }))]} />
        <Dropdown variant="outlined" label="Device" name="deviceId" defaultValue={deviceId ?? ""} submitOnChange options={[{ value: "", label: "All devices" }, ...devices.map((d) => ({ value: d.id, label: d.name }))]} />
        <Dropdown variant="outlined" label="Event type" name="type" defaultValue={type ?? ""} submitOnChange options={[{ value: "", label: "All events" }, ...EVENT_TYPES.map((t) => ({ value: t, label: eventLabel(t) }))]} />
        <SearchField name="q" defaultValue={text ?? ""} placeholder="Search events" label="Search events" />
        <button>Search</button>
        <Link href="/logs" className="secondary">Reset</Link>
      </FilterBar>

      {flagGroups.length > 0 && (
        <section className="alert" role="alert">
          <Icon name="alert" />
          <div>
            <strong>Log chain problems: {flagTotal} open</strong>
            <p>The log chain on these devices has a gap or a break. The entries are kept, because a broken chain is worth reading. Dismissing only stops this alert; the flags and entries stay, and the dismissal is logged.</p>
            <ul>
              {flagGroups.map((g) => (
                <li key={`${g.deviceId}-${g.kind}`}>
                  <b>{names.get(g.userId) ?? "?"}, {g.deviceName}:</b> {KINDS[g.kind]}{" "}
                  {g.count === 1 ? `at entry ${g.firstSeq}` : `${g.count} times (entries ${g.firstSeq} to ${g.lastSeq})`}, {g.count === 1 ? "found" : "latest found"} <LocalTime ts={g.latestAt} />
                </li>
              ))}
            </ul>
            <div className="card-actions"><DismissFlagsButton userId={userId} deviceId={deviceId} label={`${userId || deviceId ? "Dismiss these" : "Dismiss all"} ${flagTotal}`} /></div>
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
      {shown.length === 0 && <EmptyState icon="search" title="No events match">Try a different User, device or search.</EmptyState>}
      {more && <p><Link href={nextHref} className="secondary">Older events</Link></p>}
    </>
  );
}
