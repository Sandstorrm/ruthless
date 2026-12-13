// Allwinner firmware ("awbms", seen on a KB1008) refuses to start an app's services unless the app is on the maker's
// allow list, whatever Android's battery settings say. The Guard then sends no heartbeat, never counts as docked and
// holds no time limits. Only the maker's system apps may change the list, so this changes it the way a person would:
// on the maker's screen, over ADB. The device keeps the list, so it is needed once.

import type { Driver, DriverContext } from "../types";

const MANAGER = "com.softwinner.awmanager/.AwManager";
const UI_FILE = "/sdcard/ruthless-screen.xml";
/** How far down the maker's list is searched before giving up. */
const MAX_PAGES = 15;

/** The maker's list of allowed packages. */
async function allowList(ctx: DriverContext): Promise<string[]> {
  const list = /User Whitelist:\s*\.*\[([^\]]*)\]/.exec((await ctx.shell("dumpsys background whitelist")).out)?.[1] ?? "";
  return list.split(",").map((s) => s.trim()).filter(Boolean);
}

/** The switch in the row named `label`, from a dump of the maker's screen: where to tap it, and whether it is on. */
export function findSwitch(xml: string, label: string): { on: boolean; x: number; y: number } | null {
  let title = "";
  for (const [node] of xml.matchAll(/<node [^>]*>/g)) {
    const attr = (name: string) => new RegExp(` ${name}="([^"]*)"`).exec(node)?.[1] ?? "";
    const id = attr("resource-id");
    if (id.endsWith(":id/title")) title = attr("text");
    else if (id.endsWith(":id/switchWidget") && title === label) {
      const b = /\[(\d+),(\d+)\]\[(\d+),(\d+)\]/.exec(attr("bounds"));
      if (b) return { on: attr("checked") === "true", x: Math.round((+b[1] + +b[3]) / 2), y: Math.round((+b[2] + +b[4]) / 2) };
    }
  }
  return null;
}

/** A wait, on the device. */
const pause = (ctx: DriverContext, seconds = 0.5) => ctx.shell(`sleep ${seconds}`);

/**
 * How long the screen is left alone before the tap: a notification's banner or the tablet's own taskbar may lie over the
 * row, and both go away by themselves.
 */
const SETTLE_S = 6;

const dump = async (ctx: DriverContext) => (await ctx.shell(`uiautomator dump ${UI_FILE} >/dev/null && cat ${UI_FILE}; rm -f ${UI_FILE}`, { timeoutMs: 30_000 })).out;
const listOf = (xml: string) => /resource-id="[^"]*:id\/app_list"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/.exec(xml);

/** The screen saves a second after a switch is tapped: waits until the list is no longer `before`. */
async function saved(ctx: DriverContext, before: string[]): Promise<void> {
  for (let i = 0; i < 10; i++) {
    await pause(ctx);
    if ((await allowList(ctx)).join() !== before.join()) return;
  }
}

/** Opens the maker's screen and scrolls until the app's row is on it, and leaves it there. False when there is none. */
async function showRow(ctx: DriverContext): Promise<boolean> {
  if (/\bError\b/.test((await ctx.shell(`am start -W -n ${MANAGER}`)).out)) return false;
  let xml = await dump(ctx);
  // Just woken, the screen may take a moment to be drawn.
  for (let i = 0; i < 6 && !listOf(xml); i++) {
    await pause(ctx);
    xml = await dump(ctx);
  }
  for (let page = 0; page < MAX_PAGES; page++) {
    if (findSwitch(xml, ctx.app.label)) return true;
    const list = listOf(xml);
    if (!list) return false;
    // Well clear of the bottom edge: a swipe from down there pulls up the taskbar.
    const x = Math.round((+list[1] + +list[3]) / 2), height = +list[4] - +list[2];
    await ctx.shell(`input swipe ${x} ${Math.round(+list[2] + height * 0.7)} ${x} ${Math.round(+list[2] + height * 0.2)} 400`);
    const next = await dump(ctx);
    // It did not move: there is nothing further down.
    if (next === xml) return false;
    xml = next;
  }
  return false;
}

/** Finds the app's row, lets the screen settle, and taps the switch if it is not `on` already. */
async function flip(ctx: DriverContext, on: boolean): Promise<void> {
  if (!(await showRow(ctx))) return;
  await pause(ctx, SETTLE_S);
  // What is there now, not what was: the row may have moved.
  const found = findSwitch(await dump(ctx), ctx.app.label);
  if (!found || found.on === on) return;
  const before = await allowList(ctx);
  await ctx.shell(`input tap ${found.x} ${found.y}`);
  await saved(ctx, before);
}

const driver: Driver = {
  async allowed(ctx) {
    return (await allowList(ctx)).includes(ctx.app.package);
  },
  async allow(ctx) {
    const before = await allowList(ctx);
    // A second go, for a tap that something else took.
    for (let attempt = 0; attempt < 2; attempt++) {
      await flip(ctx, true);
      const after = await allowList(ctx);
      if (after.includes(ctx.app.package)) {
        // Leaving the screen is only for when it is done.
        await ctx.shell("input keyevent KEYCODE_HOME");
        return;
      }
      // The screen shows names, not packages. If another app of the same name got allowed instead, take that back.
      if (after.some((p) => !before.includes(p))) {
        await flip(ctx, false);
        break;
      }
    }
    // Not done: the screen is left up, at the row, for a person to tap.
    await showRow(ctx);
  },
};
export default driver;
