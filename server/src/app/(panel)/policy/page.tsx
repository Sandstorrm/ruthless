import { listApps } from "@/lib/apps";
import { deviceCards, requirePanel } from "@/lib/panel";
import { getSharedPolicy } from "@/lib/policies";
import { PolicyEditor } from "../policy-editor";

export const dynamic = "force-dynamic";

export default async function SharedPolicyPage() {
  const db = await requirePanel();
  const features = [...new Set(deviceCards(db).flatMap((d) => d.features))];
  return (
    <>
      <h1>Shared policy</h1>
      <p className="muted">Applies to every User. A User&apos;s own policy is merged over it.</p>
      <PolicyEditor scope="shared" initial={getSharedPolicy(db)} apps={listApps(db)} features={features} />
    </>
  );
}
