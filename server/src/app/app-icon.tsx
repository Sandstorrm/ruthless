import type { CSSProperties } from "react";
import { appShape } from "@/lib/app-shape";

/** An app's initial in a circle that morphs into the app's own shape on hover (see lib/app-shape.ts). */
export function AppIcon({ id, label }: { id: string; label: string }) {
  const { polygon, tilt } = appShape(id);
  return (
    <span className="app-icon" aria-hidden="true" style={{ "--shape": polygon, "--tilt": `${tilt}deg` } as CSSProperties}>
      {label.trim().charAt(0).toUpperCase()}
    </span>
  );
}
