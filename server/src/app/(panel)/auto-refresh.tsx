"use client";
import { useRouter } from "next/navigation";
import { useEffect } from "react";

/** Re-reads the page's server data every few seconds while it is visible, so a tablet that docks or undocks shows at once. */
export function AutoRefresh({ everyMs = 5000 }: { everyMs?: number }) {
  const router = useRouter();
  useEffect(() => {
    const timer = setInterval(() => { if (!document.hidden) router.refresh(); }, everyMs);
    return () => clearInterval(timer);
  }, [router, everyMs]);
  return null;
}
