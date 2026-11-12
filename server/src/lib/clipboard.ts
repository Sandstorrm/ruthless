/**
 * Copies [text] to the clipboard. `navigator.clipboard` only exists on secure pages (HTTPS or localhost), and the panel is
 * often opened over plain HTTP on the local network, so fall back to selecting a hidden field and `execCommand("copy")`.
 * The field goes inside [within] (the open dialog, if any): a modal dialog makes everything outside it inert, and an inert field cannot be selected.
 */
export async function copyText(text: string, within?: Element | null): Promise<boolean> {
  if (window.isSecureContext && navigator.clipboard) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // Fall through to the older way.
    }
  }
  const field = document.createElement("textarea");
  field.value = text;
  field.setAttribute("readonly", "");
  field.style.cssText = "position:fixed;top:0;left:0;opacity:0;pointer-events:none";
  const host = within ?? document.body;
  const before = document.activeElement as HTMLElement | null;
  host.appendChild(field);
  try {
    field.select();
    field.setSelectionRange(0, text.length);
    return document.execCommand("copy");
  } catch {
    return false;
  } finally {
    field.remove();
    before?.focus?.();
  }
}
