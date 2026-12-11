import { parseReleases, versionName } from "./version-name";

/** Written into the bundle by build.mjs (and by vitest.config.ts): the repo version this Dock was built from. */
declare const __DOCK_VERSION__: number;
/** Also written in: schema/RELEASES as "1:78,2:85". */
declare const __DOCK_RELEASES__: string;
export const VERSION: number = __DOCK_VERSION__;

const RELEASES = parseReleases(__DOCK_RELEASES__);
/** How a build code is shown (1, 1-79; schema/RELEASES). Comparisons use the code, never this. */
export const nameOf = (code: number): string => versionName(code, RELEASES);
/** This Dock's own name. */
export const VERSION_NAME: string = nameOf(VERSION);
