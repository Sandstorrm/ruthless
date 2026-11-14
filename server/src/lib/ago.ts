// Client-safe: panel.ts reads the database, and client components need this too.

/** "3 min ago", "2 days ago". */
export function ago(ts: number | null, now = Date.now()): string {
  if (ts === null) return "never";
  const s = Math.max(0, Math.round((now - ts) / 1000));
  if (s < 60) return "just now";
  if (s < 3600) return `${Math.floor(s / 60)} min ago`;
  if (s < 86400) return `${Math.floor(s / 3600)} h ago`;
  return `${Math.floor(s / 86400)} d ago`;
}
