"use client";
import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { useScrollEdges } from "@/app/scroll-edges";
import { useViewSlide } from "@/app/view-slide";
import { span } from "@/lib/span";
import type { UsageHistory } from "@/lib/usage-history";

const WEEKDAYS = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
/** How many apps get a colour of their own; the rest are grey (globals.css, `--viz-1` to `--viz-8`). */
const COLORS = 8;
/** The logs the chart is made of reach the Server every few minutes. */
const REFRESH_MS = 60_000;
/** The round numbers a chart can top out at. */
const TOPS = [15, 30, 60, 120, 180, 240, 360, 480, 720, 960, 1440].map((m) => m * 60_000);

type Apps = Record<string, number>;

const sum = (apps: Apps) => Object.values(apps).reduce((s, ms) => s + ms, 0);
const dateOf = (day: string) => new Date(`${day}T00:00:00Z`);
const before = (day: string) => new Date(dateOf(day).getTime() - 86_400_000).toISOString().slice(0, 10);
const dayName = (day: string, today: string) => {
  const d = dateOf(day);
  return day === today ? "Today" : day === before(today) ? "Yesterday" : `${WEEKDAYS[d.getUTCDay()]} ${d.getUTCDate()} ${MONTHS[d.getUTCMonth()]}`;
};
const hourName = (h: number) => `${h % 12 || 12} ${h < 12 ? "AM" : "PM"}`;
const axis = (ms: number) => (ms >= 3_600_000 ? `${ms / 3_600_000}h` : Number.isInteger(ms / 60_000) ? `${ms / 60_000}m` : "");

/** One bar, cut into its apps: the most used of all at the bottom, so an app keeps its place from bar to bar. */
function Bar({ apps, max, order, color, label, name, selected, onClick }: {
  apps: Apps; max: number; order: string[]; color: (app: string) => string;
  /** Under the bar. */
  label: ReactNode;
  /** Said for it: the day or hour and what is in it. */
  name: string;
  selected: boolean; onClick: () => void;
}) {
  const total = sum(apps);
  return (
    <button type="button" className="usage-bar" aria-pressed={selected} aria-label={name} title={name} onClick={onClick}>
      <span className="usage-col">
        {total > 0 && (
          <span className="usage-stack" style={{ height: `${Math.min(100, (total / max) * 100)}%` }}>
            {order.filter((id) => (apps[id] ?? 0) > 0).map((id) => <i key={id} style={{ flexGrow: apps[id], background: color(id) }} />)}
          </span>
        )}
      </span>
      <small>{label}</small>
    </button>
  );
}

/**
 * Time in apps: a bar for every day there is, scrolled sideways with today at the right, each cut into the apps that took
 * the time. A tap on a day shows its hours, a tap on an hour just that hour. The apps are listed underneath with their
 * colours, in a box that scrolls.
 */
export function UsageChart({ userId, initial, labels, limits, live, today }: {
  userId: string;
  initial: UsageHistory;
  /** Names of the apps by id. Only these, and those with a limit, are shown. */
  labels: Record<string, string>;
  limits: Record<string, number>;
  /** Today's totals as the devices last reported them, which run ahead of the logs. */
  live: { day: string | null; usageMs: Apps };
  /** What today's row of an app says: its time against any limit, and the meter. */
  today: (app: string, ms: number) => { text: ReactNode; extra?: ReactNode };
}) {
  const [history, setHistory] = useState(initial);
  /** The day looked at; null is today, also once it is tomorrow. */
  const [picked, setPicked] = useState<string | null>(null);
  const [byHour, setByHour] = useState(false);
  const [hour, setHour] = useState<number | null>(null);
  const [hours, setHours] = useState<{ day: string; hours: Apps[] } | null>(null);
  const shownDay = picked ?? history.today;

  const known = useCallback((apps: Apps): Apps => Object.fromEntries(Object.entries(apps).filter(([id, ms]) => (id in labels && ms >= 1000) || id in limits)), [labels, limits]);
  const days = history.days.map((d) => ({ day: d.day, apps: known(d.day === history.today && live.day === history.today ? live.usageMs : d.apps) }));

  const loadHours = useCallback(async (day: string) => {
    const res = await fetch(`/api/admin/users/${userId}/usage?day=${day}`, { cache: "no-store" }).catch(() => null);
    if (res?.ok) setHours((await res.json()) as { day: string; hours: Apps[] });
  }, [userId]);
  useEffect(() => {
    const poll = setInterval(async () => {
      const res = await fetch(`/api/admin/users/${userId}/usage`, { cache: "no-store" }).catch(() => null);
      if (res?.ok) setHistory((await res.json()) as UsageHistory);
      if (byHour) void loadHours(shownDay);
    }, REFRESH_MS);
    return () => clearInterval(poll);
  }, [userId, byHour, shownDay, loadHours]);

  // Colours go by how much each app was used over all the days, so they stay put while days and hours are looked at.
  const totals: Apps = {};
  for (const d of days) for (const [id, ms] of Object.entries(d.apps)) totals[id] = (totals[id] ?? 0) + ms;
  const order = Object.keys(totals).sort((a, b) => totals[b] - totals[a]);
  const color = (id: string) => { const at = order.indexOf(id); return at >= 0 && at < COLORS ? `var(--viz-${at + 1})` : "var(--viz-other)"; };

  const day = days.find((d) => d.day === shownDay) ?? days[days.length - 1];
  const ofDay = hours?.day === shownDay ? hours.hours.map(known) : null;
  const inHour = byHour && hour !== null ? ofDay?.[hour] : undefined;
  const listed = Object.entries(inHour ?? day.apps).sort((a, b) => b[1] - a[1]);
  const resetHour = Number(history.reset.slice(0, 2));
  const clock = (i: number) => (resetHour + i) % 24;
  const top = (max: number) => TOPS.find((t) => t >= max) ?? max;
  const max = byHour ? top(Math.max(1, ...(ofDay ?? []).map(sum))) : top(Math.max(1, ...days.map((d) => sum(d.apps))));
  const what = (apps: Apps) => (sum(apps) < 1000 ? "nothing" : span(sum(apps)));

  // The days open scrolled to today, and come back where they were left after a look at some hours.
  const at = useRef<number | null>(null);
  const edges = useScrollEdges<HTMLDivElement>();
  const scroller = useCallback((el: HTMLDivElement | null) => {
    if (!el) return;
    el.scrollLeft = at.current ?? el.scrollWidth;
    const keep = () => { at.current = el.scrollLeft; };
    el.addEventListener("scroll", keep, { passive: true });
    const done = edges(el);
    return () => { el.removeEventListener("scroll", keep); done?.(); };
  }, [edges]);
  const list = useScrollEdges<HTMLDivElement>();
  const view = useViewSlide<HTMLDivElement>(byHour ? "hours" : "days", ["days", "hours"]);

  return (
    <div className="usage-chart">
      <div className="usage-head">
        <strong>{byHour && hour !== null ? `${hourName(clock(hour))} to ${hourName(clock(hour + 1))}` : dayName(shownDay, history.today)} · {what(inHour ?? day.apps)}</strong>
        {byHour && <button type="button" className="link" onClick={() => { setByHour(false); setHour(null); }}>All days</button>}
      </div>
      <div className="view" ref={view}>
        <div className="usage-plot">
          <div className="usage-axis" aria-hidden="true"><span>{axis(max)}</span><span>{axis(max / 2)}</span></div>
          {!byHour ? (
            <div className="usage-scroll scrolls-across" ref={scroller}>
              <div className="usage-bars">
                {days.map((d, i) => {
                  const date = dateOf(d.day);
                  return (
                    <Bar key={d.day} apps={d.apps} max={max} order={order} color={color} selected={d.day === shownDay}
                      name={`${dayName(d.day, history.today)}: ${what(d.apps)}. Show its hours.`}
                      label={<>{WEEKDAYS[date.getUTCDay()].slice(0, 2)}<br />{i === 0 || date.getUTCDate() === 1 ? MONTHS[date.getUTCMonth()] : date.getUTCDate()}</>}
                      onClick={() => { setPicked(d.day === history.today ? null : d.day); setHour(null); setByHour(true); void loadHours(d.day); }} />
                  );
                })}
              </div>
            </div>
          ) : !ofDay ? (
            <div className="usage-scroll usage-loading"><span className="loader" /></div>
          ) : (
            <div className="usage-scroll">
              <div className="usage-bars hours">
                {ofDay.map((apps, i) => (
                  <Bar key={i} apps={apps} max={max} order={order} color={color} selected={hour === i}
                    name={`${hourName(clock(i))}: ${what(apps)}`} label={i % 6 === 0 ? `${clock(i) % 12 || 12}${clock(i) < 12 ? "a" : "p"}` : ""}
                    onClick={() => setHour(hour === i ? null : i)} />
                ))}
              </div>
            </div>
          )}
        </div>
      </div>
      <div className="usage-list scrolls" ref={list}>
        {listed.length === 0 && <p className="muted">Nothing used {byHour && hour !== null ? "in this hour" : shownDay === history.today ? "yet today" : "that day"}.</p>}
        {listed.map(([id, ms]) => {
          const row = shownDay === history.today && hour === null ? today(id, ms) : { text: span(ms), extra: undefined };
          return (
            <div className="usage-row" key={id}>
              <i className="usage-swatch" style={{ background: color(id) }} />
              <strong>{labels[id] ?? id}</strong>
              <span className="usage-value">{row.text}</span>
              {row.extra && <div className="usage-extra">{row.extra}</div>}
            </div>
          );
        })}
      </div>
    </div>
  );
}
