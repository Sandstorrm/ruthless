"use client";
import { useEffect, useRef, useState } from "react";
import { heroBlobs, type HeroBlob, type HeroKind } from "@/lib/hero-shapes";

function Blob({ blob, size, seconds, offset }: { blob: HeroBlob; size: "big" | "small"; seconds: number; offset: number }) {
  const frames = [...blob.frames, blob.frames[0]];
  const times = frames.map((_, i) => (i / (frames.length - 1)).toFixed(3)).join(";");
  const splines = blob.frames.map(() => "0.45 0 0.55 1").join(";");
  return (
    <svg className={`hero-blob ${size}`} data-motion={blob.motion} viewBox="-8 -8 116 116">
      <path fillRule="evenodd" d={blob.frames[0]}>
        <animate attributeName="d" values={frames.join(";")} keyTimes={times} keySplines={splines} calcMode="spline" dur={`${seconds}s`} begin={`-${offset}s`} repeatCount="indefinite" />
      </path>
    </svg>
  );
}

/** Two animated blobs behind a header, each one wobbling toward a shape that suits the page (see lib/hero-shapes.ts). */
export function HeroBlobs({ kind, seed }: { kind: HeroKind; seed?: string }) {
  const [blobs, setBlobs] = useState<{ big: HeroBlob; small: HeroBlob } | null>(null);
  const ref = useRef<HTMLDivElement>(null);
  // Built after the page loads, so the server does not send tens of kilobytes of path data for decoration.
  useEffect(() => setBlobs(heroBlobs(kind, seed)), [kind, seed]);
  useEffect(() => {
    if (blobs && window.matchMedia("(prefers-reduced-motion: reduce)").matches) ref.current?.querySelectorAll("svg").forEach((svg) => svg.pauseAnimations());
  }, [blobs]);
  return (
    <div className="hero-blobs" aria-hidden="true" ref={ref}>
      {blobs && (
        <>
          <Blob blob={blobs.big} size="big" seconds={12} offset={3} />
          <Blob blob={blobs.small} size="small" seconds={9} offset={5} />
        </>
      )}
    </div>
  );
}
