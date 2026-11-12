"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { SwitchRow } from "@/app/controls";
import { savePrefs } from "@/lib/prefs";

/** What the panel shows, kept in this browser like the theme. */
export function DisplaySettings({ showDockNames }: { showDockNames: boolean }) {
  const router = useRouter();
  const [dockNames, setDockNames] = useState(showDockNames);
  return (
    <div className="card">
      <SwitchRow label="Show Dock names" hint="Names the Dock on the Home card and says which Dock saw a tablet. Off, the panel just says Dock. The Docks list in this page always shows them. Saved in this browser only."
        checked={dockNames} onChange={(on) => { setDockNames(on); savePrefs({ showDockNames: on }); router.refresh(); }} />
    </div>
  );
}
