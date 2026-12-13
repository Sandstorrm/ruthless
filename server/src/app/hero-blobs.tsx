"use client";
import { useEffect, useRef, useState } from "react";
import { heroBlobs, liveBlobs, type HeroBlob, type HeroKind } from "@/lib/hero-shapes";

function Blob({ blob, className, seconds, offset }: { blob: HeroBlob; className: string; seconds: number; offset: number }) {
  const frames = [...blob.frames, blob.frames[0]];
  const times = frames.map((_, i) => (i / (frames.length - 1)).toFixed(3)).join(";");
  const splines = blob.frames.map(() => "0.45 0 0.55 1").join(";");
  return (
    <svg className={className} data-motion={blob.motion} viewBox="-8 -8 116 116">
      <path fillRule={blob.fillRule ?? "evenodd"} d={blob.frames[0]}>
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
          <Blob blob={blobs.big} className="hero-blob big" seconds={12} offset={3} />
          <Blob blob={blobs.small} className="hero-blob small" seconds={9} offset={5} />
        </>
      )}
    </div>
  );
}

/** The header's kind of blob in the empty live box, four of them in the shapes of what a device is used for. */
export function LiveBlobs({ still }: { still?: boolean }) {
  const [blobs, setBlobs] = useState<HeroBlob[] | null>(null);
  const ref = useRef<HTMLSpanElement>(null);
  useEffect(() => setBlobs(liveBlobs()), []);
  // They morph from inside the SVG, which only the SVG can stop.
  useEffect(() => {
    const stop = still || window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    ref.current?.querySelectorAll("svg").forEach((svg) => (stop ? svg.pauseAnimations() : svg.unpauseAnimations()));
  }, [blobs, still]);
  return (
    <span className="live-blobs" aria-hidden="true" ref={ref}>
      {blobs?.map((blob, i) => <Blob key={i} blob={blob} className="live-blob" seconds={[12, 10, 9, 11][i]} offset={i * 2 + 1} />)}
    </span>
  );
}
