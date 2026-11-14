// Test helper: a dispatch that only queues, since no Dock is connected in a unit test.
import type { Db } from "@/db";
import { queueDockCommand } from "./commands";
import type { DockDispatch } from "./docks";

export const dispatchDockCommandForTest = (db: Db): DockDispatch => (dockId, input) => queueDockCommand(db, dockId, input);
