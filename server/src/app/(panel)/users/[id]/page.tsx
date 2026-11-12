import Link from "next/link";
import { notFound } from "next/navigation";
import { eq } from "drizzle-orm";
import { users } from "@/db/schema";
import { listApps } from "@/lib/apps";
import { deviceCards, readPrefs, requirePanel } from "@/lib/panel";
import { getSharedPolicy, getUserPolicy } from "@/lib/policies";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";
import { Avatar } from "@/app/avatar";
import { Icon } from "@/app/icons";
import { DeleteUserButton } from "../../delete-user-button";
import { DeviceRow } from "../../device-row";
import { PageHero } from "../../page-hero";
import { PairingButton } from "../../pairing-button";
import { PolicyEditor } from "../../policy-editor";

export const dynamic = "force-dynamic";

export default async function UserPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const db = await requirePanel();
  const { showPackages } = await readPrefs();
  const user = db.select().from(users).where(eq(users.id, id)).get();
  const policy = getUserPolicy(db, id);
  if (!user || !policy) notFound();
  const devices = deviceCards(db, id);
  const features = [...new Set(devices.flatMap((d) => d.features))];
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
          {devices.map((d) => <DeviceRow key={d.id} device={d} detail="os" />)}
        </div>
        <div className="card-actions">
          <PairingButton userId={id} serverUrl={getSetting(db, SERVER_URL_KEY)} />
          <Link href={`/logs?userId=${id}`} className="secondary"><Icon name="logs" />Logs for {user.name}</Link>
        </div>
      </section>
      <h2>Policy</h2>
      <PolicyEditor scope="user" userId={id} initial={policy} shared={getSharedPolicy(db)} apps={listApps(db, id)} features={features} showPackages={showPackages} pin={{ scope: id, label: user.name, value: policy.pin, hint: `Replaces the shared PIN for ${user.name}. Unset, they use the shared one.` }} />
      <h2>Delete</h2>
      <DeleteUserButton userId={id} name={user.name} devices={devices.length} />
    </>
  );
}
