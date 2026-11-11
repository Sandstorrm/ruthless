import Link from "next/link";
import { ago, requirePanel, userCards } from "@/lib/panel";
import { AddUserForm } from "./add-user-form";
import { PairingButton } from "./pairing-button";

export const dynamic = "force-dynamic";

export default async function Home() {
  const db = await requirePanel();
  const cards = userCards(db);
  const flagged = cards.filter((c) => c.tamperFlags > 0);
  return (
    <>
      <h1>Home</h1>
      {flagged.length > 0 && (
        <section className="alert">
          <strong>Log chain problems</strong>
          {flagged.map((c) => (
            <div key={c.id}>
              {c.name}: {c.tamperFlags} flagged <Link href={`/logs?userId=${c.id}`}>See logs</Link>
            </div>
          ))}
        </section>
      )}
      <div className="cards">
        {cards.map((c) => (
          <section className="card" key={c.id}>
            <h2><Link href={`/users/${c.id}`}>{c.name}</Link></h2>
            {c.devices.length === 0 && <p className="muted">No devices yet.</p>}
            {c.devices.map((d) => (
              <div className="device" key={d.id}>
                <span className={d.online ? "dot on" : "dot"} title={d.online ? "Online" : "Offline"} />
                <span>{d.name}</span>
                <small className="muted">
                  {d.online ? "online" : `seen ${ago(d.lastSeenAt)}`}
                  {d.batteryPercent !== undefined && ` · ${d.batteryPercent}%${d.charging ? " charging" : ""}`}
                  {d.version !== null && ` · v${d.version}`}
                </small>
              </div>
            ))}
            <PairingButton userId={c.id} />
          </section>
        ))}
      </div>
      {cards.length === 0 && <p className="muted">No Users yet. Add the first one below.</p>}
      <AddUserForm />
    </>
  );
}
