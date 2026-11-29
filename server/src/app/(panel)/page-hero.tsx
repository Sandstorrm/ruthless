import type { ReactNode } from "react";
import { HeroBlobs } from "@/app/hero-blobs";
import type { HeroKind } from "@/lib/hero-shapes";

/** The big colored header every panel page starts with. `actions` are buttons for the page as a whole; they sit at the top right, or under the text on a narrow screen. */
export function PageHero({ title, tone = "primary", kind, seed, icon, actions, children }: {
  kind: HeroKind;
  seed?: string; title: string; tone?: "primary" | "secondary" | "tertiary" | "blend"; icon?: ReactNode; actions?: ReactNode; children?: ReactNode }) {
  return (
    <header className="hero" data-tone={tone}>
      <HeroBlobs kind={kind} seed={seed} />
      {icon}
      <h1>{title}</h1>
      {children && <p className="lead">{children}</p>}
      {actions && <div className="hero-actions">{actions}</div>}
    </header>
  );
}
