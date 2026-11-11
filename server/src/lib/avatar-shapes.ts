// Material 3 Expressive shapes: lobed outlines drawn as r = base * (1 + amp * cos(n * angle)).
export interface Lobed {
  n: number;
  amp: number;
  base: number;
}

export const LOBED_SHAPES: Lobed[] = [
  { n: 9, amp: 0.07, base: 0.9 }, // cookie
  { n: 6, amp: 0.14, base: 0.78 }, // flower
  { n: 12, amp: 0.05, base: 0.92 }, // sunny
  { n: 4, amp: 0.16, base: 0.76 }, // clover
  { n: 14, amp: 0.09, base: 0.86 }, // burst
];

/** The same name always gets the same shape. */
export const lobedFor = (name: string): Lobed => LOBED_SHAPES[[...name].reduce((sum, c) => sum + c.charCodeAt(0), 0) % LOBED_SHAPES.length];
