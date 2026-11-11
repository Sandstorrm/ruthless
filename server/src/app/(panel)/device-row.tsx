import { Icon } from "@/app/icons";
import { ago, type DeviceCard } from "@/lib/panel";

export function DeviceRow({ device: d, detail }: { device: DeviceCard; detail?: "os" }) {
  const meta = [
    d.online ? undefined : d.lastSeenAt === null ? "Not seen yet" : `Seen ${ago(d.lastSeenAt)}`,
    d.batteryPercent !== undefined ? `${d.batteryPercent}%${d.charging ? " charging" : ""}` : undefined,
    detail === "os" ? d.osVersion : undefined,
    d.version !== null ? `v${d.version}` : undefined,
  ].filter(Boolean).join(" · ");
  return (
    <div className="device">
      <span className="device-icon"><Icon name={d.icon} /></span>
      <div>
        <strong>{d.name}</strong>
        {meta && <span className="meta">{meta}</span>}
      </div>
      <span className={d.online ? "chip ok" : "chip"}>{d.online && <span className="dot" />}{d.online ? "Online" : "Offline"}</span>
    </div>
  );
}
