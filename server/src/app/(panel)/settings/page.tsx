import { cookies } from "next/headers";
import { getGrantsCount } from "@/lib/grant-settings";
import { getHeartbeatMs } from "@/lib/heartbeat";
import { dockCards, readPrefs, requirePanel, userCards } from "@/lib/panel";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";
import { parseTheme, THEME_COOKIE } from "@/lib/theme";
import { LogoutButton } from "../logout-button";
import { PageHero } from "../page-hero";
import { AppearanceSettings } from "./appearance-settings";
import { DisplaySettings } from "./display-settings";
import { DocksSettings } from "./docks-settings";
import { GrantSettings } from "./grant-settings";
import { HeartbeatSettings } from "./heartbeat-settings";
import { ServerUrlSettings } from "./server-url-settings";

export const dynamic = "force-dynamic";

export default async function SettingsPage() {
  const db = await requirePanel();
  const users = userCards(db).map((u) => ({ id: u.id, name: u.name, devices: u.devices.map((d) => ({ id: d.id, name: d.name })) }));
  const { showDockNames } = await readPrefs();
  const theme = parseTheme((await cookies()).get(THEME_COOKIE)?.value);
  return (
    <>
      <PageHero title="Settings" tone="blend" kind="settings">Make the panel yours, and sign out.</PageHero>
      <h2>Appearance</h2>
      <AppearanceSettings initial={theme} />
      <DisplaySettings showDockNames={showDockNames} />
      <h2 id="server-url">Server</h2>
      <ServerUrlSettings saved={getSetting(db, SERVER_URL_KEY)} />
      <h2>Devices</h2>
      <HeartbeatSettings savedMs={getHeartbeatMs(db)} />
      <GrantSettings count={getGrantsCount(db)} />
      <h2>Docks</h2>
      <DocksSettings initial={{ docks: dockCards(db), serverVersion: Number(process.env.RUTHLESS_VERSION) }} users={users} serverUrlSet={!!getSetting(db, SERVER_URL_KEY)} showDockNames={showDockNames} />
      <h2>Session</h2>
      <div className="card">
        <div className="setting">
          <div><strong>Signed in as admin</strong><small>Ruthless v{process.env.RUTHLESS_VERSION}</small></div>
          <LogoutButton />
        </div>
      </div>
    </>
  );
}
