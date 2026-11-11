import type { ReactNode } from "react";
import { HeroBlobs } from "@/app/hero-blobs";
import type { HeroKind } from "@/lib/hero-shapes";

/** The big colored header every panel page starts with. */
export function PageHero({ title, tone = "primary", kind, seed, icon, children }: {
  kind: HeroKind;
  seed?: string; title: string; tone?: "primary" | "secondary" | "tertiary" | "blend"; icon?: ReactNode; children?: ReactNode }) {
  return (
    <header className="hero" data-tone={tone}>
      <HeroBlobs kind={kind} seed={seed} />
      {icon}
      <h1>{title}</h1>
      {children && <p className="lead">{children}</p>}
    </header>
  );
}
