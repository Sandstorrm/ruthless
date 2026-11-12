// The heartbeat interval's limits, in their own file so the panel's client code can import them without the database.
export const HEARTBEAT_MIN_MS = 1_000;
export const HEARTBEAT_MAX_MS = 60 * 60 * 1000;
export const HEARTBEAT_DEFAULT_MS = 5 * 60 * 1000;
