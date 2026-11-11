"use client";
import { useEffect, useState } from "react";

const format = (ts: number, timeZone?: string) => new Date(ts).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short", timeZone });

/** A time in the viewer's own time zone. The server renders UTC first, since it does not know the viewer's zone. */
export function LocalTime({ ts }: { ts: number }) {
  const [text, setText] = useState(() => format(ts, "UTC"));
  useEffect(() => setText(format(ts)), [ts]);
  return <time dateTime={new Date(ts).toISOString()}>{text}</time>;
}
