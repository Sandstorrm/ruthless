import { getDb } from "@/db";
import { dockCommands } from "@/lib/dock-commands";
import { dockBundleInfo } from "@/lib/dock-files";
import { lookUpDockCode } from "@/lib/docks";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";
import { SetupCommands } from "./setup-commands";

export const metadata = { title: "Set up a Dock" };
export const dynamic = "force-dynamic";

/**
 * Where the one-time setup link leads in a browser, on the computer that is going to be the Dock. Public, so it shows
 * nothing but the command for a code that still works.
 */
export default async function DockSetupPage({ params }: { params: Promise<{ code: string }> }) {
  const { code } = await params;
  const db = getDb();
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  const bundle = await dockBundleInfo();
  const found = serverUrl && bundle ? lookUpDockCode(db, code) : null;
  const problem = !serverUrl ? "The Server URL is not set in the panel, so there is nothing to download the Dock from."
    : !bundle ? "This Server was built without the Dock program, so it has nothing to hand out."
    : found?.state === "locked" ? "Too many wrong codes. Wait 10 minutes, then open the link again."
    : found?.state === "dead" ? "This setup link was used or has expired. In the panel, open Settings > Docks > Add a Dock for a new one."
    : null;
  return (
    <main className="setup-dock">
      <h1>Set up a Dock</h1>
      {problem ? <p className="card" role="alert">{problem}</p> : found?.state === "ok" && (
        <>
          <p className="muted">Run this on the computer that will hold the devices&apos; USB cables. It downloads the Dock from the Ruthless Server, checks it, and pairs with this one-time code.</p>
          <SetupCommands commands={dockCommands(serverUrl!, bundle!.sha256, found.code)} expiresAt={found.expiresAt} />
          <p className="muted">When the Dock has paired, it shows up in the panel under Settings &gt; Docks, and this link stops working.</p>
        </>
      )}
    </main>
  );
}
