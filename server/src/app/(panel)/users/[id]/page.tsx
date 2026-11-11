import Link from "next/link";
import { notFound } from "next/navigation";
import { eq } from "drizzle-orm";
import { users } from "@/db/schema";
import { listApps } from "@/lib/apps";
import { ago, deviceCards, requirePanel } from "@/lib/panel";
import { getSharedPolicy, getUserPolicy } from "@/lib/policies";
import { DeleteUserButton } from "../../delete-user-button";
import { PairingButton } from "../../pairing-button";
import { PolicyEditor } from "../../policy-editor";

export const dynamic = "force-dynamic";

export default async function UserPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const db = await requirePanel();
  const user = db.select().from(users).where(eq(users.id, id)).get();
  const policy = getUserPolicy(db, id);
  if (!user || !policy) notFound();
  const devices = deviceCards(db, id);
  const features = [...new Set(devices.flatMap((d) => d.features))];
  return (
    <>
      <h1>{user.name}</h1>
      <section>
        <h2>Devices</h2>
        {devices.length === 0 && <p className="muted">No devices yet.</p>}
        {devices.map((d) => (
          <div className="device" key={d.id}>
            <span className={d.online ? "dot on" : "dot"} />
            <span>{d.name}</span>
            <small className="muted">
              {d.online ? "online" : `seen ${ago(d.lastSeenAt)}`}
              {d.osVersion && ` · ${d.osVersion}`}
              {d.version !== null && ` · v${d.version}`}
            </small>
          </div>
        ))}
        <PairingButton userId={id} />
        <p><Link href={`/logs?userId=${id}`}>Logs for {user.name}</Link></p>
      </section>
      <section>
        <h2>Policy</h2>
        <PolicyEditor scope="user" userId={id} initial={policy} shared={getSharedPolicy(db)} apps={listApps(db, id)} features={features} />
      </section>
      <section>
        <h2>Delete</h2>
        <DeleteUserButton userId={id} name={user.name} devices={devices.length} />
      </section>
    </>
  );
}
