"use client";
import { useState } from "react";
import { Icon } from "@/app/icons";
import type { TabletCard } from "@/lib/dock-tablets";
import { SetupDialog, TabletRow, useDocks, type DocksPayload, type UserChoice } from "./docks-ui";

/** Tablets a Dock has found that still need something from you. Shows nothing when there are none. */
export function HomeTablets({ initial, users, showDockNames }: { initial: DocksPayload; users: UserChoice[]; showDockNames: boolean }) {
  const { docks } = useDocks(initial);
  const [target, setTarget] = useState<TabletCard | null>(null);
  const rows = docks.flatMap((d) => d.tablets.filter((t) => t.need !== "set_up").map((t) => ({ d, t })));
  if (rows.length === 0 && target === null) return null;
  return (
    <>
      {rows.length > 0 && (
        <section className="notice" aria-label="Tablets found by a Dock">
          <Icon name="tablet" />
          <div>
            <strong>{rows.some((r) => r.t.need === "new") ? "New tablet detected via Dock" : "Tablets found by a Dock"}</strong>
            <div className="devices">
              {rows.map(({ d, t }) => <TabletRow key={`${d.id}/${t.serial}`} tablet={t} dockName={showDockNames ? d.name : undefined} dockOnline={d.online} onSetup={setTarget} />)}
            </div>
          </div>
        </section>
      )}
      <SetupDialog target={target} users={users} onClose={() => setTarget(null)} />
    </>
  );
}
