import { Fragment, type CSSProperties, type ReactNode } from "react";
import { Icon, type IconName } from "@/app/icons";

/**
 * The one card for a device, a tablet a Dock found, or a Dock itself: icon, name, a line of facts, optional notes, then
 * status chips and buttons on the right (below, on a narrow screen). Lists of devices use this and nothing else, so they
 * look the same everywhere.
 *
 * `name` goes inside the bold title. For a card that opens something, pass a `<button className="device-open">` as the name:
 * its click area stretches over the whole card (see globals.css), and the buttons in `actions` stay clickable on top of it.
 * `dialog` is rendered right after the card, not inside it, so the card's own styles do not reach into it.
 */
export function DeviceTile({ deviceId, icon, name, meta, notes, chips, actions, dialog, clickable }: {
  /** A paired device: its card gets an id and a view transition name, so a move to another User can fly from one card to the other. */
  deviceId?: string;
  icon: IconName;
  name: ReactNode;
  meta?: string;
  notes?: ReactNode;
  chips?: ReactNode;
  actions?: ReactNode;
  dialog?: ReactNode;
  clickable?: boolean;
}) {
  return (
    <>
      <div className={clickable ? "device clickable" : "device"} {...(deviceId && { id: `device-${deviceId}`, style: { viewTransitionName: `device-${deviceId}` } as CSSProperties })}>
        <div className="device-main">
          <span className="device-icon"><Icon name={icon} /></span>
          <div className="device-text">
            <strong>{name}</strong>
            {meta && (
              <span className="meta">
                {/* The facts are joined with " · " by every caller. Each stays whole when the line wraps ("Guard v66" never splits).
                    "Seen just now" can be a minute older by the time the browser draws it: the span with the text is the one to say so on. */}
                {meta.split(" · ").map((fact, i) => <Fragment key={i}>{i > 0 && " · "}<span className="nowrap" suppressHydrationWarning>{fact}</span></Fragment>)}
              </span>
            )}
            {notes}
          </div>
        </div>
        <div className="device-side">{chips}{actions}</div>
      </div>
      {dialog}
    </>
  );
}
