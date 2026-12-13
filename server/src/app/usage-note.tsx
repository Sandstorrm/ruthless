import { DockLink } from "./dock-link";

/**
 * Counting time in apps needs usage access, which only a Dock can give: daily limits and Usage depend on it.
 * [missing] names the devices that lack it, which turns the line into a warning.
 */
export function UsageNote({ missing, onLink }: { missing: string[]; /** For a popup, which closes as the link is followed. */ onLink?: () => void }) {
  return missing.length === 0
    ? <span className="usage-note">Counting needs each device to have been plugged into a <DockLink onClick={onLink} /> once.</span>
    : <span className="why">Not counted on {missing.join(", ")}, so daily limits do not work there. Plug {missing.length === 1 ? "it" : "them"} into a <DockLink onClick={onLink} /> once.</span>;
}
