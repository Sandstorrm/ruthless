"use client";
import { useRef, type ReactNode } from "react";
import { ColumnGrip, useResizableColumns, type ColumnOptions } from "./column-resize";

export interface DataColumn {
  label: string;
  /** Narrowest the column may get when dragged, in px. */
  min: number;
}

/**
 * The panel's list table: the App list on the Policy and User pages and the Logs list are both this.
 * A header that stays at the top of the screen while the list scrolls, columns you can drag (ticks at the header edges; arrow keys
 * work, double-click puts them back; widths are kept per table in this browser), and rows that turn into small cards on a narrow screen.
 * `children` is the `<tbody>`. `className` names the table's own look (`app-table`, `log-table`).
 */
export function DataTable({ storageKey, columns, fit, className, children }: {
  storageKey: string;
  columns: DataColumn[];
  fit?: ColumnOptions["fit"];
  className: string;
  children: ReactNode;
}) {
  const table = useRef<HTMLTableElement>(null);
  const sized = useResizableColumns(table, { storageKey, mins: columns.map((c) => c.min), fit });
  return (
    <div className="table-wrap">
      <table className={`data-table ${className}${sized.cols ? " sized" : ""}`} ref={table}>
        {sized.cols && <colgroup>{sized.cols.map((share, i) => <col key={i} style={{ width: `${(share * 100).toFixed(3)}%` }} />)}</colgroup>}
        <thead>
          <tr>
            {columns.map((c, i) => (
              <th key={c.label}>{c.label}{i < columns.length - 1 && <ColumnGrip label={c.label} {...sized.grip(i)} />}</th>
            ))}
          </tr>
        </thead>
        {children}
      </table>
    </div>
  );
}
