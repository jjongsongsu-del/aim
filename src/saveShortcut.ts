import { onMounted, onUnmounted } from "vue";

// Resolve the active action at keydown so cached tabs never receive a save.
function shortcut(event: KeyboardEvent) {
  if (event.defaultPrevented || !event.ctrlKey || event.altKey || event.shiftKey || event.metaKey ||
      (event.code !== "KeyS" && event.key.toLowerCase() !== "s")) return;

  const buttons = Array.from(document.querySelectorAll<HTMLButtonElement>('button[aria-keyshortcuts="Control+S"]'))
    .filter(button => button.getClientRects().length);
  if (!buttons.length) return;
  event.preventDefault();
  if (event.isComposing || event.repeat) return;

  const focus = document.activeElement;
  const modal = focus?.closest("dialog[open]") ?? null;
  if (!modal && document.querySelector("dialog[open]")) return;
  const scope = focus?.closest("[data-save-scope]");
  const candidates = buttons.filter(button =>
    button.closest("dialog[open]") === modal && (!scope || scope.contains(button))
  );
  // Ambiguous or disabled actions must never fall through to a different editor.
  if (candidates.length !== 1) return;
  const button = candidates[0];
  if (!button.matches(":disabled") && !button.closest("[inert]")) button.click();
}

export function useSaveShortcut() {
  onMounted(() => window.addEventListener("keydown", shortcut, true));
  onUnmounted(() => window.removeEventListener("keydown", shortcut, true));
}
