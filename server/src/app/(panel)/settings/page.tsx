import { users } from "@/db/schema";
import { requirePanel } from "@/lib/panel";
import { getSharedPolicy, getUserPolicy } from "@/lib/policies";
import { PinSettings } from "./pin-settings";

export const dynamic = "force-dynamic";

export default async function SettingsPage() {
  const db = await requirePanel();
  const rows = db.select().from(users).orderBy(users.name).all().map((u) => ({ scope: u.id, label: u.name, pin: getUserPolicy(db, u.id)?.pin }));
  return (
    <>
      <h1>Settings</h1>
      <h2>Offline PIN</h2>
      <p className="muted">
        One shared PIN, with an optional PIN per User. Devices only receive a hash of it. Online devices get a changed PIN within a few seconds; offline ones at their next sync.
      </p>
      <PinSettings shared={getSharedPolicy(db).pin} users={rows} />
    </>
  );
}
