/** Shared presentation helpers, scoped to the companion's own elements. */
export function confirmAction(host, title, message, confirmLabel = "Continue") {
  return new Promise(resolve => {
    const dialog = document.createElement("ha-dialog");
    dialog.headerTitle = title;
    dialog.width = "small";
    const text = document.createElement("p");
    text.textContent = message;
    const footer = document.createElement("div");
    footer.slot = "footer";
    footer.style.cssText = "display:flex;justify-content:flex-end;gap:8px;padding:16px 24px";
    let accepted = false;
    for (const [label, accept] of [["Cancel", false], [confirmLabel, true]]) {
      const button = document.createElement("ha-button");
      button.appearance = accept ? "accent" : "plain";
      button.textContent = label;
      button.onclick = () => { accepted = accept; dialog.open = false; };
      footer.append(button);
    }
    dialog.append(text, footer);
    dialog.addEventListener("closed", () => { dialog.remove(); resolve(accepted); }, {once: true});
    host.shadowRoot.append(dialog);
    dialog.open = true;
  });
}

/** Use HA cards while retaining the editor's already-bound child controls. */
export function nativeCards(root) {
  for (const old of root.querySelectorAll("div.card")) {
    const card = document.createElement("ha-card");
    for (const attribute of old.attributes) card.setAttribute(attribute.name, attribute.value);
    card.append(...old.childNodes);
    old.replaceWith(card);
  }
}
