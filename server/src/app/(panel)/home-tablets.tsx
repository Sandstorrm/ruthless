"use client";
import { useState } from "react";
import { Icon } from "@/app/icons";
import { showOnHome } from "@/lib/dock-need";
import type { TabletCard } from "@/lib/dock-tablets";
import { SetupDialog, TabletRow, useDocks, type DocksPayload, type UserChoice } from "./docks-ui";

/**
 * Every tablet a Dock can see that is not yet a device of a User. A tablet never just disappears from Home: it is here
 * until it is paired, and after that it is on its User's card. Shows nothing when there are none.
 */
export function HomeTablets({ initial, users, showDockNames }: { initial: DocksPayload; users: UserChoice[]; showDockNames: boolean }) {
  const { docks, reload } = useDocks(initial);
  const [target, setTarget] = useState<TabletCard | null>(null);
  const rows = docks.flatMap((d) => d.tablets.filter(showOnHome).map((t) => ({ d, t })));
  if (rows.length === 0 && target === null) return null;
  return (
    <>
      {rows.length > 0 && (
        <section className="notice" aria-label="Tablets found by a Dock">
          <Icon name="tablet" />
          <div>
            <strong>{rows.some((r) => r.t.need === "new") ? "New tablet detected via Dock" : "Tablets found by a Dock"}</strong>
            <div className="devices">
              {rows.map(({ d, t }) => <TabletRow key={`${d.id}/${t.serial}`} tablet={t} dockName={showDockNames ? d.name : undefined} dockOnline={d.online} onSetup={setTarget} onRefreshed={() => void reload()} />)}
            </div>
          </div>
        </section>
      )}
      <SetupDialog target={target} users={users} onClose={() => setTarget(null)} />
    </>
  );
}
