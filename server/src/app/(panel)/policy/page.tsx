import { listApps, policyApps } from "@/lib/apps";
import { noUsage } from "@/lib/needs-dock";
import { deviceCards, readPrefs, requirePanel } from "@/lib/panel";
import { getSharedPolicy } from "@/lib/policies";
import { PageHero } from "../page-hero";
import { PolicyEditor } from "../policy-editor";

export const metadata = { title: "Shared policy" };
export const dynamic = "force-dynamic";

export default async function SharedPolicyPage() {
  const db = await requirePanel();
  const { showPackages } = await readPrefs();
  const devices = deviceCards(db);
  const features = [...new Set(devices.flatMap((d) => d.features))];
  const policy = getSharedPolicy(db);
  return (
    <>
      <PageHero title="Shared policy" tone="tertiary" kind="policy">Applies to every User. A User&apos;s own policy is merged over it.</PageHero>
      <PolicyEditor scope="shared" noUsage={noUsage(devices)} initial={policy} apps={policyApps(listApps(db))} features={features} showPackages={showPackages} pin={{ scope: "shared", label: "Everyone", value: policy.pin, hint: "Opens the offline panel on every device, unless a User has their own." }} />
    </>
  );
}
