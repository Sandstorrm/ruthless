import Link from "next/link";
import { notFound } from "next/navigation";
import { eq } from "drizzle-orm";
import { users } from "@/db/schema";
import { listApps } from "@/lib/apps";
import { latestGuard } from "@/lib/guard-build";
import { deviceCards, readPrefs, requirePanel } from "@/lib/panel";
import { getGrantsCount } from "@/lib/grant-settings";
import { dockingFromRules } from "@/lib/docking-rules";
import { dockingStatus } from "@/lib/docking";
import { mergePolicy } from "@/lib/merge";
import { getSharedPolicy, getUserPolicy } from "@/lib/policies";
import { timersFromRules } from "@/lib/timer-rules";
import { userTimers } from "@/lib/timers";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";
import { quickSignInState } from "@/lib/quick-sign-in";
import { Avatar } from "@/app/avatar";
import { Icon } from "@/app/icons";
import { DeleteUserButton } from "../../delete-user-button";
import { DeviceRow } from "../../device-row";
import { DockingCard } from "../../docking-card";
import { PageHero } from "../../page-hero";
import { PairingButton } from "../../pairing-button";
import { PolicyEditor } from "../../policy-editor";
import { TimersCard } from "../../timers-card";

export const dynamic = "force-dynamic";

export default async function UserPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const db = await requirePanel();
  const qsi = quickSignInState(db);
  const signIn = { enabled: qsi.enabled, email: qsi.email !== null, password: qsi.passwordSet };
  const { showPackages } = await readPrefs();
  const user = db.select().from(users).where(eq(users.id, id)).get();
  const policy = getUserPolicy(db, id);
  if (!user || !policy) notFound();
  await latestGuard();
  const devices = deviceCards(db, id);
  const features = [...new Set(devices.flatMap((d) => d.features))];
  const apps = listApps(db, id);
  const effective = mergePolicy(getSharedPolicy(db), policy);
  const limits = Object.fromEntries(Object.entries(timersFromRules(effective.rules)).flatMap(([app, t]) => (t.limit === undefined ? [] : [[app, t.limit]])));
  const quick = Object.fromEntries(Object.entries(effective.appSettings).flatMap(([app, s]) => (s.quickGrantMinutes?.length ? [[app, s.quickGrantMinutes]] : [])));
  return (
    <>
      <Link href="/" className="crumb"><Icon name="back" />Home</Link>
      <PageHero title={user.name} kind="user" seed={user.name} icon={<Avatar name={user.name} />}>
        {devices.length === 0 ? "No devices paired yet." : `${devices.length} ${devices.length === 1 ? "device" : "devices"}, ${devices.filter((d) => d.online).length} online.`}
      </PageHero>
      <h2>Devices</h2>
      <section className="card">
        <div className="devices">
          {devices.length === 0 && <p className="muted">No devices yet.</p>}
          {devices.map((d) => <DeviceRow key={d.id} device={d} detail="os" signIn={signIn} />)}
        </div>
        <div className="card-actions">
          <PairingButton userId={id} serverUrl={getSetting(db, SERVER_URL_KEY)} />
          <Link href={`/logs?userId=${id}`} className="secondary"><Icon name="logs" />Logs for {user.name}</Link>
        </div>
      </section>
      <h2>Timers</h2>
      <TimersCard userId={id} apps={apps.filter((a) => a.launchable).map((a) => ({ id: a.id, label: a.label }))} limits={limits} quick={quick} initial={userTimers(db, id)} canGrant={features.includes("timed_grants")} grantsCount={getGrantsCount(db)} serverNow={Date.now()} />
      <h2>Docking</h2>
      <DockingCard
        devices={devices.flatMap((d) => { const s = dockingStatus(db, d.id); return s ? [{ id: d.id, name: d.name, enabled: s.enabled, dockedSince: s.dockedSince, checks: s.checks, penalties: s.penalties }] : []; })}
        ruleOn={dockingFromRules(effective.rules) !== undefined} canDock={features.includes("docking")}
      />
      <h2>Policy</h2>
      <PolicyEditor scope="user" userId={id} initial={policy} shared={getSharedPolicy(db)} apps={apps} features={features} showPackages={showPackages} pin={{ scope: id, label: user.name, value: policy.pin, hint: `Replaces the shared PIN for ${user.name}. Cleared, they use the shared one.`, inherited: getSharedPolicy(db).pin !== undefined }} />
      <h2>Delete</h2>
      <DeleteUserButton userId={id} name={user.name} devices={devices.length} />
    </>
  );
}
