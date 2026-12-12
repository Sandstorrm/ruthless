"use client";
import { useRouter } from "next/navigation";
import { useEffect, useRef } from "react";
import { useToast } from "@/app/toast";

/** On a Server with no address yet: offers the one this page is open on. The layout renders it only then. */
export function DefaultServerUrl() {
  const router = useRouter();
  const toast = useToast();
  const asked = useRef(false);

  useEffect(() => {
    if (asked.current) return;
    asked.current = true;
    const serverUrl = window.location.origin;
    void (async () => {
      const res = await fetch("/api/admin/settings/server-url/default", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ serverUrl }) }).catch(() => null);
      if (!res?.ok || !((await res.json()) as { saved: boolean }).saved) return;
      toast(`Server URL set to ${serverUrl}. You can change it in Settings.`);
      router.refresh();
    })();
  }, [router, toast]);

  return null;
}
