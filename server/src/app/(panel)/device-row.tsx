import { Icon } from "@/app/icons";
import { ago, type DeviceCard } from "@/lib/panel";
import { ForgetDeviceButton } from "./forget-device-button";
import { LiveViewButton } from "./live-view-button";
import { RemoveDeviceButton } from "./remove-device-button";
import { UpdateGuardButton } from "./update-guard-button";

/** `signIn`: which of the Quick sign in email and password are saved, so the Live dialog of a docked device can type them into its sign-in fields. */
export function DeviceRow({ device: d, detail, signIn }: { device: DeviceCard; detail?: "os"; signIn?: { email: boolean; password: boolean } }) {
  const meta = [
    d.online ? undefined : d.lastSeenAt === null ? "Not seen yet" : `Seen ${ago(d.lastSeenAt)}`,
    d.batteryPercent !== undefined ? `${d.batteryPercent}%${d.charging ? " charging" : ""}` : undefined,
    detail === "os" ? d.osVersion : undefined,
    d.version !== null ? `Guard v${d.version}` : undefined,
  ].filter(Boolean).join(" · ");
  return (
    <div className="device">
      <div className="device-main">
        <span className="device-icon"><Icon name={d.icon} /></span>
        <div className="device-text">
          <strong>{d.name}</strong>
          {meta && <span className="meta">{meta}</span>}
        </div>
      </div>
      <div className="device-side">
        {d.removalRequestedAt !== null && <span className="chip warn">Removal pending</span>}
        {d.outdated && <span className="chip warn">Out of date</span>}
        {d.outdated && d.online && d.latestVersion !== null && d.removalRequestedAt === null && <UpdateGuardButton deviceId={d.id} name={d.name} version={d.latestVersion} />}
        <span className={d.docked || d.online ? "chip ok" : "chip"}>{(d.docked || d.online) && <span className="dot" />}{d.docked ? "Docked" : d.online ? "Online" : "Offline"}</span>
        {d.online && d.removalRequestedAt === null && d.features.includes("current_app") && <LiveViewButton deviceId={d.id} name={d.name} canScreenshot={d.features.includes("screenshot")} docked={d.docked} signIn={signIn ?? { email: false, password: false }} />}
        {d.removalRequestedAt === null ? <RemoveDeviceButton deviceId={d.id} name={d.name} online={d.online} /> : <ForgetDeviceButton deviceId={d.id} name={d.name} />}
      </div>
    </div>
  );
}
