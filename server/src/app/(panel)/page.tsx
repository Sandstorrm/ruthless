import Link from "next/link";
import { Avatar } from "@/app/avatar";
import { Icon } from "@/app/icons";
import { dockCards, requirePanel, userCards } from "@/lib/panel";
import { AddUserForm } from "./add-user-form";
import { DeviceRow } from "./device-row";
import { HomeTablets } from "./home-tablets";
import { PageHero } from "./page-hero";

export const dynamic = "force-dynamic";

export default async function Home() {
  const db = await requirePanel();
  const cards = userCards(db);
  const flagged = cards.filter((c) => c.tamperFlags > 0);
  const allDevices = cards.flatMap((c) => c.devices);
  const devices = allDevices.length;
  const online = allDevices.filter((d) => d.online).length;
  return (
    <>
      <PageHero title="Home" kind="home">Every User, their devices, and whether anything needs your attention.</PageHero>
      <div className="stats">
        <div className="stat"><b>{cards.length}</b><span>{cards.length === 1 ? "User" : "Users"}</span></div>
        <div className="stat"><b>{online}<small>/{devices}</small></b><span>devices online</span></div>
      </div>
      {flagged.length > 0 && (
        <section className="alert" role="alert">
          <Icon name="alert" />
          <div>
            <strong>Log chain problems</strong>
            {flagged.map((c) => (
              <p key={c.id}>
                {c.name}: {c.tamperFlags} flagged. <Link href={`/logs?userId=${c.id}`}>See logs</Link>
              </p>
            ))}
          </div>
        </section>
      )}
      <HomeTablets
        initial={{ docks: dockCards(db), serverVersion: Number(process.env.RUTHLESS_VERSION) }}
        users={cards.map((c) => ({ id: c.id, name: c.name, devices: c.devices.map((d) => ({ id: d.id, name: d.name })) }))}
      />
      <div className="cards">
        {cards.map((c, i) => (
          <section className="card" data-tone={i % 3} key={c.id}>
            <div className="card-head">
              <Avatar name={c.name} />
              <h2><Link href={`/users/${c.id}`} aria-label={`${c.name}: open policy and devices`}>{c.name}</Link></h2>
              {c.tamperFlags > 0 && <span className="chip bad">{c.tamperFlags} flagged</span>}
              <span className="open-hint" aria-hidden="true"><Icon name="next" /></span>
            </div>
            <div className="devices">
              {c.devices.length === 0 && <p className="muted">No devices yet.</p>}
              {c.devices.map((d) => <DeviceRow key={d.id} device={d} />)}
            </div>
          </section>
        ))}
      </div>
      {cards.length === 0 && (
        <div className="empty">
          <span className="brand-mark"><Icon name="plus" /></span>
          <strong>No Users yet</strong>
          <span>Add the first one below, then pair their tablet.</span>
        </div>
      )}
      <AddUserForm />
    </>
  );
}
