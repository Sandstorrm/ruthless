import { cookies } from "next/headers";
import { getGrantsCount } from "@/lib/grant-settings";
import { getPlayStoreWhileDocked } from "@/lib/play-store-setting";
import { getHeartbeatMs } from "@/lib/heartbeat";
import { dockCards, readPrefs, requirePanel } from "@/lib/panel";
import { getServerUrls } from "@/lib/server-addresses";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";
import { wifiState } from "@/lib/setup-wifi";
import { quickSignInState } from "@/lib/quick-sign-in";
import { getTimeZone } from "@/lib/zone-time";
import { parseTheme, THEME_COOKIE } from "@/lib/theme";
import { FlashTarget } from "@/app/flash-target";
import { LogoutButton } from "../logout-button";
import { PageHero } from "../page-hero";
import { AppearanceSettings } from "./appearance-settings";
import { DisplaySettings } from "./display-settings";
import { DocksSettings } from "./docks-settings";
import { QuickSignInSettings } from "./quick-sign-in-settings";
import { GrantSettings } from "./grant-settings";
import { PlayStoreSettings } from "./play-store-settings";
import { HeartbeatSettings } from "./heartbeat-settings";
import { ServerUrlSettings } from "./server-url-settings";
import { TimeZoneSettings } from "./time-zone-settings";
import { WifiSettings } from "./wifi-settings";

export const metadata = { title: "Settings" };
export const dynamic = "force-dynamic";

export default async function SettingsPage() {
  const db = await requirePanel();
  const { showDockNames } = await readPrefs();
  const theme = parseTheme((await cookies()).get(THEME_COOKIE)?.value);
  return (
    <>
      <FlashTarget />
      <PageHero title="Settings" tone="blend" kind="settings" actions={<LogoutButton />}>How the panel looks, where the devices reach it, and how they behave. Ruthless v{process.env.RUTHLESS_VERSION}, signed in as admin.</PageHero>
      <h2>Appearance</h2>
      <AppearanceSettings initial={theme} />
      <DisplaySettings showDockNames={showDockNames} />
      <h2 id="server-url">Server</h2>
      <ServerUrlSettings saved={getServerUrls(db)} />
      <TimeZoneSettings saved={getTimeZone(db)} />
      <h2>Devices</h2>
      <HeartbeatSettings savedMs={getHeartbeatMs(db)} />
      <GrantSettings count={getGrantsCount(db)} />
      <PlayStoreSettings whileDocked={getPlayStoreWhileDocked(db)} />
      <QuickSignInSettings {...quickSignInState(db)} />
      <WifiSettings saved={wifiState(db)} />
      <h2>Docks</h2>
      <DocksSettings initial={{ docks: dockCards(db), serverVersion: Number(process.env.RUTHLESS_VERSION) }} serverUrlSet={!!getSetting(db, SERVER_URL_KEY)} showDockNames={showDockNames} />
    </>
  );
}
