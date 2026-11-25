import {confirmAction, nativeCards} from "./ha-ui.js?v=0.1.69";
/* GVS Hass Companion panel page: overview, setup checklist and settings for one panel (admin only).
 * Route: /dahoam/<entry_id>/<tab>. Existing editors (mappings, doorbell, installer) are embedded. */
const VERSION = new URL(import.meta.url).searchParams.get("v") || "dev";
const TABS = [["overview", "Overview"], ["display", "Show on panel"], ["calendar", "Calendar"], ["shopping", "Shopping list"], ["knx", "KNX"], ["doorbell", "Doorbell"], ["maintenance", "Maintenance"]];
const EDITORS = {
  knx: ["mapping-workspace.js", "dahoam-mapping-workspace"],
  doorbell: ["bell-workspace.js", "dahoam-bell-workspace"],
  maintenance: ["deployment-workspace.js", "dahoam-deployment-workspace"],
};
const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const ago = (iso) => {
  if (!iso) return "never";
  const s = Math.max(0, (Date.now() - Date.parse(iso)) / 1000);
  return s < 90 ? "just now" : s < 5400 ? `${Math.round(s / 60)} min ago` : s < 129600 ? `${Math.round(s / 3600)} h ago` : `${Math.round(s / 86400)} days ago`;
};
const HOME_LABELS = {active: "Panel app selected as Home", test: "Installed for preview", gvs: "GVS app selected as Home"};
const COMMAND_LABELS = {test: "Test mode · commands suppressed", normal: "Normal mode", unknown: "Command mode unavailable"};
const RECEIVER_LABELS = {audio: "Audio", leds: "LEDs", camera: "Camera", bell: "Doorbell"};

/** HA form elements are lazy-loaded by the frontend; load them the way card editors do. */
let formsReady;
const loadForms = () => formsReady ||= (async () => {
  if (customElements.get("ha-form") && customElements.get("ha-selector")) return true;
  try {
    const helpers = await window.loadCardHelpers();
    const card = await helpers.createCardElement({type: "entities", entities: []});
    await card.constructor.getConfigElement();
    await Promise.race([Promise.all([customElements.whenDefined("ha-form"), customElements.whenDefined("ha-selector")]),
      new Promise((_, reject) => setTimeout(() => reject(new Error("timeout")), 8000))]);
    return true;
  } catch (_) { return false; }
})();

const CARD_SCHEMA = [
  {name: "name", required: true, selector: {text: {}}},
  {name: "scene_on", required: true, selector: {entity: {domain: "scene"}}},
  {name: "scene_off", required: true, selector: {entity: {domain: "scene"}}},
  {name: "areas", required: true, selector: {area: {multiple: true}}},
  {name: "room", required: true, selector: {area: {}}},
  {name: "favorite", selector: {boolean: {}}},
  {name: "exclude_entities", selector: {entity: {domain: "light", multiple: true}}},
  {name: "advanced", type: "expandable", title: "Advanced: KNX relative dimming", schema: [
    {name: "relative_dimming", selector: {object: {}}}]},
];
const CARD_LABELS = {name: "Name", scene_on: "On scene", scene_off: "Off scene", areas: "Rooms containing lights",
  room: "Show in room", favorite: "Show in Favorites", exclude_entities: "Exclude lights", relative_dimming: "KNX relative dimming routes"};

const CALENDAR_COLORS = {cyan: ["Cyan", "#009fc7"], amber: ["Amber", "#ed9c20"], green: ["Green", "#4c9573"],
  blue: ["Blue", "#4b7da5"], rose: ["Rose", "#d4587a"], violet: ["Violet", "#8a6cc9"]};
const calendarSchema = (type, editing) => [
  {name: "type", required: true, selector: {select: {mode: "list", options: [
    {value: "entity", label: "Home Assistant calendar"}, {value: "ics", label: "ICS link (Google, iCloud, Outlook, …)"}]}}},
  type === "ics" ? {name: "url", required: !editing, selector: {text: {type: "url"}}}
    : {name: "entity_id", required: true, selector: {entity: {domain: "calendar"}}},
  {name: "name", required: type === "ics", selector: {text: {}}},
  ...(type === "ics" ? [] : [{name: "default", selector: {boolean: {}}}]),
  {name: "color", required: true, selector: {select: {mode: "dropdown", options: Object.entries(CALENDAR_COLORS).map(([value, [label]]) => ({value, label}))}}},
];
const CALENDAR_LABELS = {type: "Source", entity_id: "Calendar", url: "Calendar link", name: "Name on the panel", color: "Colour",
  default: "Default calendar for new events"};

class DahoamPanel extends HTMLElement {
  constructor() { super(); this.attachShadow({mode: "open"}); this.state = null; this.editors = {}; }
  set hass(value) {
    this._hass = value;
    for (const editor of Object.values(this.editors)) editor.hass = value;
    for (const el of this.shadowRoot.querySelectorAll("ha-selector,ha-form,ha-menu-button")) el.hass = value;
    if (!this.started && this.profile) this.start();
  }
  get hass() { return this._hass; }
  /** HA assigns this element a "panel" property; never name a method "panel". */
  set narrow(value) { this._narrow = value; this.toggleAttribute("narrow", !!value); this.updateMenu(); }
  /** On narrow screens HA hides its sidebar; its own menu button opens it, as on other HA pages. */
  updateMenu() {
    const slot = this.shadowRoot.querySelector("#menu");
    if (!slot) return;
    let button = slot.querySelector("ha-menu-button");
    if (this._narrow && customElements.get("ha-menu-button")) {
      if (!button) { button = document.createElement("ha-menu-button"); slot.append(button); }
      button.hass = this._hass; button.narrow = true;
    } else if (button) button.remove();
  }
  set route(value) {
    const [, profile = "", tab = "overview"] = (value?.path || "").split("/");
    const changed = profile !== this.profile;
    const previousTab = this.tab;
    this.profile = profile; this.tab = TABS.some(([t]) => t === tab) ? tab : "overview";
    if (changed) { this.started = false; this.editors = {}; this.state = null; this.accountDraft = false; this.s7Draft = ""; this.draftTargets = null; this.editingCard = null; this.editingCalendar = null; this.targetError = ""; }
    if (this.tab === "doorbell" && previousTab !== this.tab) this.editors.doorbell?.refreshTrigger();
    if (this._hass && !this.started) this.start(); else this.render();
  }
  connectedCallback() { this.timer = setInterval(() => this.refresh(), 10000); }
  disconnectedCallback() { clearInterval(this.timer); }
  async start() {
    if (!this.profile) { this.started = true; await this.loadList(); return; }
    this.started = true; this.renderShell(); await this.refresh();
  }
  async call(type, {message = "", onError, ...extra} = {}) {
    this.error = this.message = "";
    const profile = this.profile;
    let saved = false;
    try {
      const state = await this._hass.callWS({type, profile_id: profile, ...extra});
      if (profile !== this.profile) return false;
      this.state = state; this.message = message; saved = true;
    } catch (error) {
      if (profile !== this.profile) return false;
      const detail = error.message || String(error);
      if (onError) onError(detail); else this.error = detail;
    }
    this.render();
    return saved;
  }
  async refresh() {
    if (this._hass && !this.profile && this.started) { await this.loadList(); return; }
    if (!this._hass || !this.profile || this.loading || this.editingCard || this.editingCalendar || this.draftTargets) return;
    this.loading = true;
    try { this.state = await this._hass.callWS({type: "dahoam/page/get", profile_id: this.profile}); this.loadError = ""; }
    catch (error) { this.loadError = error.message || String(error); }
    finally { this.loading = false; this.render(); }
  }
  async navigate(tab) {
    const editor = this.editors[this.tab];
    if (editor?.saving || editor?.busy || this.savingShopping || this.savingTargets || this.savingCard || this.savingCalendar || this.savingAccount || this.savingS7 || this.importingProject) {
      this.render(); return;
    }
    const root = this.tabPanel(this.tab);
    const dirty = editor?.dirty
      || this.tab === "display" && (this.draftTargets || this.editingCard)
      || this.tab === "shopping" && this.shoppingDraft !== undefined
      || this.tab === "maintenance" && this.accountDraft
      || this.tab === "knx" && (this.s7Draft || root.querySelector("#knxproj")?.files.length || root.querySelector("#knxpass")?.value);
    if (dirty && !await confirmAction(this, "Unsaved changes", "Discard unsaved changes on this tab?", "Discard")) {
      this.render(); return;
    }
    if (dirty) {
      editor?.discardDraft?.();
      if (this.tab === "shopping") { this.shoppingDraft = undefined; delete root.dataset.view; }
      if (this.tab === "display") {
        this.draftTargets = null; this.editingCard = null; this.targetError = "";
        root.innerHTML = ""; delete root.dataset.built;
      } else if (this.tab === "knx") {
        this.s7Draft = "";
        root.querySelector("#knxproj").value = "";
        root.querySelector("#knxpass").value = "";
      } else if (this.tab === "maintenance") {
        this.accountDraft = false;
        root.querySelector("#account").value = this.state.account.user_id;
      }
      this.error = this.message = "";
    }
    history.pushState(null, "", `/dahoam/${this.profile}/${tab}`);
    window.dispatchEvent(new CustomEvent("location-changed"));
  }
  /** /dahoam: every panel with its setup progress and next step. */
  async loadList() {
    try { this.list = await this._hass.callWS({type: "dahoam/page/list"}); this.loadError = ""; }
    catch (error) { this.loadError = error.message || String(error); }
    this.renderList();
  }
  renderList() {
    const rows = this.list || [];
    const progress = (r) => r.total ? Math.round(100 * r.done / r.total) : 100;
    this.shadowRoot.innerHTML = `${this.styles()}<div class="page"><header><span id="menu"></span><ha-icon-button class="back" href="/config/integrations/integration/dahoam" label="Back to GVS Hass Companion" path="M20,11H7.83L13.42,5.41L12,4L4,12L12,20L13.42,18.59L7.83,13H20V11Z"></ha-icon-button><h1>Panels</h1></header><main>
      ${this.loadError ? `<p class="error" role="alert">${esc(this.loadError)}</p>` : ""}
      ${rows.map((r) => `<a class="card panel-row" href="/dahoam/${esc(r.profile_id)}${r.next ? "/" + esc(r.next.tab === "overview" ? "" : r.next.tab) : ""}">
        <div class="row"><h2>${esc(r.title)}</h2><span class="pill ${r.connected ? "ok" : "warn"}">${r.connected ? "Connected" : `Offline · last seen ${esc(ago(r.last_seen))}`}</span></div>
        <div class="bar" role="progressbar" aria-label="Setup of ${esc(r.title)}" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${progress(r)}"><div style="width:${progress(r)}%"></div></div>
        <div class="row"><span class="muted">${r.next ? `Next: <strong>${esc(r.next.title)}</strong> · ${esc(r.next.detail)}` : "Setup complete"}</span><span class="muted">${r.done} of ${r.total}</span></div></a>`).join("")
        || (this.list ? '<div class="card"><p>No panels yet.</p></div>' : '<div class="card"><p>Loading panels…</p></div>')}
      <div class="card"><h2>Add a panel</h2><p class="muted">Home Assistant discovers GVS devices on your network and shows them under <a href="/config/integrations/dashboard">Settings → Devices &amp; services</a> as discovered. You can also add one by hand there with <strong>Add integration → GVS Hass Companion</strong>.</p></div>
    </main></div>`;
    nativeCards(this.shadowRoot);
    this.updateMenu();
  }
  renderShell() {
    this.shadowRoot.innerHTML = `${this.styles()}<div class="page">
      <header><span id="menu"></span><ha-icon-button class="back" href="/config/integrations/integration/dahoam" label="Back to GVS Hass Companion" path="M20,11H7.83L13.42,5.41L12,4L4,12L12,20L13.42,18.59L7.83,13H20V11Z"></ha-icon-button><h1 id="title">Panel settings</h1><span id="conn" class="pill"></span></header>
      <nav aria-label="Panel settings"><ha-tab-group>${TABS.map(([t, label]) => `<ha-tab-group-tab panel="${t}" data-tab="${t}">${label}</ha-tab-group-tab>`).join("")}</ha-tab-group></nav>
      <main><ha-alert alert-type="error" role="alert" class="error" hidden></ha-alert><ha-alert alert-type="success" role="status" class="message" hidden></ha-alert>${TABS.map(([t]) => `<section role="tabpanel" data-panel="${t}" hidden></section>`).join("")}</main></div>`;
    this.shadowRoot.querySelector("ha-tab-group").addEventListener("wa-tab-show", (event) => { if (event.detail.name !== this.tab) this.navigate(event.detail.name); });
    this.updateMenu();
  }
  render() {
    if (!this.started || !this.shadowRoot.querySelector("nav")) return;
    const s = this.state;
    this.shadowRoot.querySelectorAll("ha-tab-group-tab").forEach((b) => b.active = b.dataset.tab === this.tab);
    this.shadowRoot.querySelectorAll("[role=tabpanel]").forEach((p) => p.hidden = p.dataset.panel !== this.tab);
    const alert = this.shadowRoot.querySelector("[role=alert]");
    alert.textContent = this.error || this.loadError || ""; alert.hidden = !alert.textContent;
    const status = this.shadowRoot.querySelector("[role=status]");
    status.textContent = this.message || ""; status.hidden = !this.message;
    if (!s) { this.tabPanel("overview").innerHTML = '<div class="card"><p>Loading panel status…</p></div>'; return; }
    this.shadowRoot.querySelector("#title").textContent = s.title;
    const conn = this.shadowRoot.querySelector("#conn");
    conn.textContent = s.connected ? "Connected" : `Offline · last seen ${ago(s.last_seen)}`;
    conn.className = "pill " + (s.connected ? "ok" : "warn");
    ({overview: () => this.renderOverview(), display: () => this.renderDisplay(), calendar: () => this.renderCalendarTab(), shopping: () => this.renderShoppingTab(), knx: () => this.renderKnx(),
      doorbell: () => this.renderEditorTab("doorbell"), maintenance: () => this.renderMaintenance()})[this.tab]();
    nativeCards(this.shadowRoot);
  }
  tabPanel(tab) { return this.shadowRoot.querySelector(`[data-panel="${tab}"]`); }

  renderOverview() {
    const s = this.state, c = s.checklist, dep = s.deployment, m = s.mapping;
    const appUp = dep.app_current ?? (!!dep.app_sha256 && dep.app_sha256 === dep.bundled_app);
    const appVersion = dep.installed_app_version || (dep.app_sha256 || "").slice(0, 12);
    const pct = c.total ? Math.round(100 * c.done / c.total) : 100;
    this.tabPanel("overview").innerHTML = `
      <div class="grid">
        <div class="card stat"><span class="label">Connection</span><strong>${s.connected ? "Connected" : "Offline"}</strong><small>${s.connected ? "Live updates" : s.last_seen ? `Last seen ${esc(ago(s.last_seen))}` : "Not connected yet"}</small></div>
        <div class="card stat"><span class="label">Last recorded installation</span><strong>${HOME_LABELS[dep.mode] || "Home selection unknown"}</strong><small class="${s.command_mode === "test" ? "warn" : ""}">${COMMAND_LABELS[s.command_mode] || COMMAND_LABELS.unknown}</small>${appVersion ? `<small>${esc(appVersion)} · ${appUp ? "Up to date" : "Update available"}</small>` : ""}</div>
        <div class="card stat"><span class="label">Configured for this panel</span><strong>${s.entities} entities</strong><small>${s.cards.length} custom card${s.cards.length === 1 ? "" : "s"}</small></div>
        <div class="card stat"><span class="label">KNX mappings</span><strong>${m.status === "ready" ? `${m.approved} approved` : m.status ? "Setup needed" : "Status unavailable"}</strong><small>${esc(c.items.find(item => item.id === "mappings")?.detail || "")}</small></div>
      </div>
      <div class="card">
        <div class="row"><h2>Setup</h2><span class="muted">${c.done} of ${c.total} done</span></div>
        <div class="bar" role="progressbar" aria-label="Setup progress" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${pct}"><div style="width:${pct}%"></div></div>
        <ol class="checklist">${c.items.filter((i) => !i.skipped).map((i) => `
          <li class="${i.done ? "done" : i.id === c.next ? "next" : ""}">
            <span class="mark" aria-hidden="true">${i.done ? "✓" : ""}</span>
            <div class="text"><strong>${esc(i.title)}${i.optional ? ' <span class="muted">· optional</span>' : ""}</strong><small>${esc(i.detail)}</small></div>
            ${i.tab !== "overview" && !i.done ? `<ha-button appearance="accent" data-go="${i.tab}" class="${i.id === c.next ? "primary" : ""}">${i.id === c.next ? "Start" : "Open"}</ha-button>` : ""}
          </li>`).join("")}</ol>
      </div>
      <div class="card"><h2>Panel receivers</h2><ul class="receivers">${Object.entries(RECEIVER_LABELS).map(([key, name]) => {
        const ready = s.receiver_readiness?.[key];
        return `<li><span>${name}</span><strong class="${ready ? "ok" : "muted"}">${ready ? "Ready" : s.receivers[key] ? "Connected · unavailable" : "Disconnected"}</strong></li>`;
      }).join("")}</ul></div>`;
    this.tabPanel("overview").querySelectorAll("[data-go]").forEach((b) => b.onclick = () => this.navigate(b.dataset.go));
  }

  async renderDisplay() {
    const s = this.state, root = this.tabPanel("display");
    if (!root.dataset.built) {
      root.dataset.built = "1";
      root.innerHTML = `
        <div class="card"><h2>Entities on the panel</h2><p class="muted">Choose what appears on this panel. Areas, floors, devices and labels also include future additions.</p>
          <div id="targets"></div><ha-alert id="target-error" alert-type="error" role="alert" hidden></ha-alert><div class="actions"><ha-button appearance="accent" id="save-targets" class="primary" disabled>Save</ha-button><ha-button appearance="plain" id="reset-targets" disabled>Discard</ha-button></div></div>
        <div class="card"><div class="row"><h2>Custom cards</h2><ha-button appearance="plain" id="add-card">Add custom card</ha-button></div><div id="cards"></div><div id="card-editor"></div></div>
        <div class="card"><h2>Favorites badges</h2><p class="muted">A row of small read-only badges at the top of the panel’s <strong>Favoriten</strong> page, for example the next waste collection or a service warning. Each badge shows the entity’s icon, name and state; tapping one opens its details. A sensor with <code>summary</code> and <code>label</code> attributes shows those instead, and scenes show their name and run on tap. An alias replaces the entity name, for example “Licht an”. Drag rows to change the order. Unavailable entities are hidden.</p>
          <ul class="list" id="badge-list"></ul><div id="badge-picker"></div><ha-alert id="badge-error" alert-type="error" role="alert" hidden></ha-alert>
          <div class="actions"><ha-button appearance="accent" id="save-badges" disabled>Save</ha-button><ha-button appearance="plain" id="reset-badges" disabled>Discard</ha-button></div></div>`;
      root.querySelector("#save-targets").onclick = async () => {
        if (!this.draftTargets || this.savingTargets) return;
        const profile = this.profile, draft = this.draftTargets;
        this.savingTargets = true; this.targetError = ""; this.renderTargets(false);
        const saved = await this.call("dahoam/page/targets", {sync_targets: draft,
          message: "Panel content saved. The panel receives it on its next sync.",
          onError: detail => { this.targetError = detail; }});
        this.savingTargets = false;
        if (profile !== this.profile) return;
        if (saved) this.draftTargets = null;
        this.renderTargets(saved);
      };
      root.querySelector("#reset-targets").onclick = () => { this.draftTargets = null; this.targetError = ""; this.renderTargets(true); };
      root.querySelector("#add-card").onclick = () => this.editCard({name: "Room lighting", favorite: true, areas: [], exclude_entities: []}, "");
    }
    this.renderTargets(false);
    this.renderBadges();
    root.querySelector("#cards").innerHTML = s.cards.length ? `<ul class="list">${s.cards.map((card) => `<li><div><strong>${esc(card.name)}</strong><small>${esc((card.areas || []).length)} room(s) · ${card.favorite ? "in Favorites" : "room only"}</small></div><div class="actions"><ha-button appearance="plain" data-edit="${esc(card.id)}">Edit</ha-button><ha-button appearance="plain" data-delete="${esc(card.id)}">Delete</ha-button></div></li>`).join("")}</ul>` : '<p class="muted">No custom cards yet.</p>';
    root.querySelectorAll("[data-edit]").forEach((b) => b.onclick = () => { const card = s.cards.find((x) => x.id === b.dataset.edit); this.editCard({...card, advanced: {relative_dimming: card.relative_dimming || {}}}, card.id); });
    root.querySelectorAll("[data-delete]").forEach((b) => b.onclick = async () => { const card = s.cards.find((x) => x.id === b.dataset.delete); if (await confirmAction(this, "Delete custom card", `Delete “${card.name}”? It disappears from the panel on its next sync; scenes and lights are not changed.`, "Delete")) this.call("dahoam/page/card_delete", {card_id: card.id, message: "Custom card deleted."}); });
  }
  /** Favoriten badges: an ordered list of {entity_id, name?}, sorted with up/down and saved as a whole. */
  async renderBadges() {
    const root = this.tabPanel("display"), saved = (this.state.badges || []).map(({entity_id, name}) => name ? {entity_id, name} : {entity_id});
    const draft = this.badgeDraft, rows = draft ?? saved, changed = !!draft && JSON.stringify(draft) !== JSON.stringify(saved);
    const save = root.querySelector("#save-badges"), reset = root.querySelector("#reset-badges");
    save.disabled = !changed || !!this.savingBadges; reset.disabled = !draft || !!this.savingBadges;
    const error = root.querySelector("#badge-error");
    error.textContent = this.badgeError || ""; error.hidden = !this.badgeError;
    const edit = (change) => { const next = (this.badgeDraft ?? saved).map((b) => ({...b})); change(next); this.badgeDraft = next; this.badgeError = ""; this.renderBadges(); };
    if (!save.onclick) {
      save.onclick = async () => {
        if (!this.badgeDraft || this.savingBadges) return;
        this.savingBadges = true; this.badgeError = ""; this.renderBadges();
        const ok = await this.call("dahoam/page/badges", {badges: this.badgeDraft,
          message: this.badgeDraft.length ? "Badges saved. The panel shows them on its next sync." : "Badges removed from the panel.",
          onError: (detail) => { this.badgeError = detail; }});
        this.savingBadges = false;
        if (ok) this.badgeDraft = undefined;
        this.renderBadges();
      };
      reset.onclick = () => { this.badgeDraft = undefined; this.badgeError = ""; this.renderBadges(); };
    }
    const list = root.querySelector("#badge-list"), view = JSON.stringify([rows, !!this.savingBadges]);
    if (list.dataset.view !== view) {
      list.dataset.view = view;
      const names = Object.fromEntries((this.state.badges || []).map((b) => [b.entity_id, b.entity_name]));
      const label = (id) => names[id] || this._hass?.states?.[id]?.attributes?.friendly_name || id;
      const GRIP = "M7,19V17H9V19H7M11,19V17H13V19H11M15,19V17H17V19H15M7,15V13H9V15H7M11,15V13H13V15H11M15,15V13H17V15H15M7,11V9H9V11H7M11,11V9H13V11H11M15,11V9H17V11H15M7,7V5H9V7H7M11,7V5H13V7H11M15,7V5H17V7H15Z",
        DEL = "M19,4H15.5L14.5,3H9.5L8.5,4H5V6H19M6,19A2,2 0 0,0 8,21H16A2,2 0 0,0 18,19V7H6V19Z";
      // One line per badge: drag handle, name, alias, remove. Rows are reordered by dragging.
      list.innerHTML = rows.length ? rows.map((b, i) => `<li class="badge-line" draggable="false" data-index="${i}">
          <ha-svg-icon class="grip" path="${GRIP}" title="Drag to reorder"></ha-svg-icon>
          <span class="badge-name" title="${esc(b.entity_id)}">${esc(label(b.entity_id))}</span>
          <ha-input label="Alias (optional)" data-alias="${i}" maxlength="40"></ha-input>
          <ha-icon-button data-remove="${i}" label="Remove badge" path="${DEL}"></ha-icon-button></li>`).join("")
        : '<li class="muted">No badges yet.</li>';
      list.querySelectorAll("[data-alias]").forEach((field) => {
        const i = +field.dataset.alias;
        field.value = rows[i].name || ""; field.placeholder = label(rows[i].entity_id); field.disabled = !!this.savingBadges;
        // Every keystroke updates the draft (and so the Save button) without rebuilding the list under the cursor.
        field.addEventListener("input", () => {
          const value = (field.value || "").trim(), next = (this.badgeDraft ?? saved).map((b) => ({...b}));
          if (value) next[i].name = value; else delete next[i].name;
          this.badgeDraft = next; this.badgeError = "";
          list.dataset.view = JSON.stringify([next, !!this.savingBadges]);
          this.renderBadges();
        });
      });
      // Only the handle starts a drag, so selecting text in the alias field never moves the row.
      list.querySelectorAll(".grip").forEach((grip) => {
        const row = grip.closest("li");
        grip.addEventListener("pointerdown", () => { if (!this.savingBadges) row.draggable = true; });
        grip.addEventListener("pointerup", () => { row.draggable = false; });
      });
      list.querySelectorAll("li[data-index]").forEach((row) => {
        row.addEventListener("dragstart", (event) => { this.badgeDrag = +row.dataset.index; event.dataTransfer.effectAllowed = "move"; event.dataTransfer.setData("text/plain", row.dataset.index); row.classList.add("dragging"); });
        row.addEventListener("dragend", () => { row.draggable = false; row.classList.remove("dragging"); list.querySelectorAll(".drop").forEach((r) => r.classList.remove("drop")); });
        row.addEventListener("dragover", (event) => { if (this.badgeDrag === undefined) return; event.preventDefault(); row.classList.add("drop"); });
        row.addEventListener("dragleave", () => row.classList.remove("drop"));
        row.addEventListener("drop", (event) => {
          event.preventDefault();
          const from = this.badgeDrag, to = +row.dataset.index;
          this.badgeDrag = undefined;
          if (from === undefined || from === to) { row.classList.remove("drop"); return; }
          edit((next) => next.splice(to, 0, next.splice(from, 1)[0]));
        });
      });
      list.querySelectorAll("[data-remove]").forEach((b) => b.onclick = () => edit((next) => next.splice(+b.dataset.remove, 1)));
    }
    const holder = root.querySelector("#badge-picker");
    if (!holder.firstChild) {
      if (!(await loadForms())) { holder.innerHTML = '<p class="error">The entity picker could not be loaded. Reload the page and try again.</p>'; return; }
      const picker = document.createElement("ha-selector");
      picker.hass = this._hass; picker.selector = {entity: {}}; picker.label = "Add badge";
      picker.addEventListener("value-changed", (event) => {
        const id = event.detail.value;
        if (id && !(this.badgeDraft ?? saved).some((b) => b.entity_id === id)) edit((next) => next.push({entity_id: id}));
        picker.value = "";
      });
      holder.append(picker);
    }
    const picker = holder.firstChild;
    picker.hass = this._hass;
    picker.disabled = !!this.savingBadges || rows.length >= 12;
  }
  async renderTargets(force) {
    const root = this.tabPanel("display"), holder = root.querySelector("#targets");
    root.querySelector("#save-targets").disabled = !this.draftTargets || this.savingTargets;
    root.querySelector("#reset-targets").disabled = !this.draftTargets || this.savingTargets;
    const alert = root.querySelector("#target-error");
    alert.textContent = this.targetError || ""; alert.hidden = !alert.textContent;
    if (holder.firstElementChild?.localName === "ha-selector") holder.firstElementChild.disabled = !!this.savingTargets;
    if (holder.firstChild && !force) return;
    if (!(await loadForms())) { holder.innerHTML = '<p class="error">The entity picker could not be loaded. Reload the page and try again.</p>'; return; }
    holder.innerHTML = "";
    const selector = document.createElement("ha-selector");
    selector.hass = this._hass; selector.selector = {target: {primary_entities_only: false}};
    selector.value = this.draftTargets || this.state.sync_targets || {};
    selector.addEventListener("value-changed", (event) => {
      if (this.savingTargets) return;
      this.draftTargets = event.detail.value || {}; this.targetError = ""; this.renderTargets(false);
    });
    holder.append(selector);
  }
  /** Calendar tab: sources shown on the panel and where the panel creates events. More options go in further cards. */
  renderCalendarTab() {
    const s = this.state, root = this.tabPanel("calendar"), list = s.calendars || [];
    if (!root.dataset.built) {
      root.dataset.built = "1";
      root.innerHTML = `
        <div class="card"><div class="row"><div><h2>Calendars on the panel</h2><p class="muted intro">Shown together on the panel’s <strong>Kalender</strong> page, each in its own colour. Up to 8 per panel.</p></div><ha-button appearance="accent" id="add-calendar">Add calendar</ha-button></div><div id="calendars"></div></div>
        <div class="card"><h2>New events from the panel</h2><p class="muted">The panel’s <strong>Neuer Termin</strong> button adds events to this calendar. Only Home Assistant calendars that accept new events can be chosen; ICS links are read-only.</p><div id="calendar-default"></div></div>`;
      root.querySelector("#add-calendar").onclick = () => {
        const used = new Set(this.state.calendars.map((c) => c.color));
        this.editCalendar({type: "entity", default: !this.state.calendars.some((c) => c.default),
          color: Object.keys(CALENDAR_COLORS).find((c) => !used.has(c)) || "cyan"}, "");
      };
    }
    root.querySelector("#add-calendar").disabled = list.length >= 8;
    const holder = root.querySelector("#calendars"), view = JSON.stringify(list);
    if (holder.dataset.view !== view) {
      holder.dataset.view = view;
      holder.innerHTML = list.length ? `<ul class="list">${list.map((c) => `<li><div class="calendar"><span class="swatch" style="background:${CALENDAR_COLORS[c.color]?.[1] || "#009fc7"}"></span><div><strong>${esc(c.label)}${c.default ? ` <span class="pill ${c.writable ? "ok" : "warn"}">${c.writable ? "Default for new events" : "Default · read-only now"}</span>` : ""}</strong><small>${esc(c.type === "ics" ? c.detail : (c.detail + (c.writable ? "" : " · read-only")))}</small></div></div><div class="actions"><ha-button appearance="plain" data-calendar-edit="${esc(c.id)}">Edit</ha-button><ha-button appearance="plain" data-calendar-delete="${esc(c.id)}">Remove</ha-button></div></li>`).join("")}</ul>`
        : `<div class="empty"><ha-icon icon="mdi:calendar-blank-outline"></ha-icon><p><strong>No calendars yet</strong><br><span class="muted">Add a Home Assistant calendar or an ICS link. The panel shows its Kalender entry once a calendar is added.</span></p></div>`;
      holder.querySelectorAll("[data-calendar-edit]").forEach((b) => b.onclick = () => {
        const c = list.find((x) => x.id === b.dataset.calendarEdit);
        this.editCalendar({type: c.type, entity_id: c.entity_id, name: c.name, color: c.color, ...(c.type === "entity" ? {default: c.default} : {})}, c.id);
      });
      holder.querySelectorAll("[data-calendar-delete]").forEach((b) => b.onclick = async () => {
        const c = list.find((x) => x.id === b.dataset.calendarDelete);
        if (await confirmAction(this, "Remove calendar", `Remove “${c.label}” from this panel? The calendar itself is not changed.`, "Remove"))
          this.call("dahoam/page/calendar_delete", {calendar_id: c.id, message: "Calendar removed."});
      });
    }
    this.renderCalendarDefault(root.querySelector("#calendar-default"), list);
  }
  renderCalendarDefault(box, list) {
    const writable = list.filter((c) => c.writable), current = list.find((c) => c.default);
    const options = [{value: "", label: "None · the panel only shows events"}, ...writable.map((c) => ({value: c.id, label: c.label}))];
    const view = JSON.stringify([options, current?.id || "", current?.writable, list.length, !!this.savingDefault]);
    if (box.dataset.view === view) return;
    box.dataset.view = view;
    if (!writable.length) {
      box.innerHTML = `<p class="${list.length ? "warn" : "muted"}">${list.length ? "None of these calendars accepts new events. Add one that does (for example a Local Calendar or Google Calendar) to create events from the panel." : "Add a calendar first."}</p>`;
      return;
    }
    box.innerHTML = `<ha-select id="default-select" label="Default calendar"></ha-select>${current && !current.writable ? '<p class="warn">The current default no longer accepts new events.</p>' : ""}`;
    const select = box.querySelector("#default-select");
    select.options = options; select.value = current?.writable ? current.id : ""; select.disabled = !!this.savingDefault;
    select.addEventListener("selected", async (event) => {
      const value = event.detail.value;
      if (value === (current?.id || "") || this.savingDefault) return;
      this.savingDefault = true; select.disabled = true;
      await this.call("dahoam/page/calendar_default", {calendar_id: value, message: value ? "Default calendar saved." : "The panel no longer creates events."});
      this.savingDefault = false; delete box.dataset.view; this.render();
    });
  }
  /** Shopping list tab: one HA to-do list, kept in sync with the panel's Einkaufsliste page. */
  async renderShoppingTab() {
    const s = this.state, root = this.tabPanel("shopping"), list = s.shopping;
    if (!root.dataset.built) {
      root.dataset.built = "1";
      root.innerHTML = `
        <div class="card"><h2>Shopping list on the panel</h2>
          <p class="muted intro">The panel shows one Home Assistant to-do list as its <strong>Einkaufsliste</strong> page. Items added or checked off on the panel, in the Home Assistant app or by voice appear everywhere straight away.</p>
          <div id="shopping-status"></div>
          <div id="shopping-picker"></div><ha-alert id="shopping-error" alert-type="error" role="alert" hidden></ha-alert>
          <div class="actions"><ha-button appearance="accent" id="shopping-save" disabled>Save</ha-button><ha-button appearance="plain" id="shopping-remove">Remove from panel</ha-button></div></div>
        <div class="card"><h2>Which lists work</h2><p class="muted">The list must allow adding items and checking them off, for example the Shopping list, Local To-do, Bring!, Todoist or Google Tasks integrations. Clearing done items on the panel also needs a list that allows deleting.</p></div>`;
      root.querySelector("#shopping-save").onclick = () => this.saveShopping(this.shoppingDraft ?? "");
      root.querySelector("#shopping-remove").onclick = async () => {
        if (await confirmAction(this, "Remove shopping list", `Remove “${this.state.shopping?.name}” from this panel? The list itself is not changed.`, "Remove"))
          this.saveShopping("");
      };
    }
    const view = JSON.stringify([list, this.shoppingDraft, !!this.savingShopping, this.shoppingError || ""]);
    if (root.dataset.view === view) return;
    root.dataset.view = view;
    const status = root.querySelector("#shopping-status");
    const can = list && [list.can_add && "add items", list.can_check && "check off", list.can_clear && "clear done items"].filter(Boolean);
    status.innerHTML = !list ? '<p class="muted">No list chosen. The panel hides its Einkaufsliste entry until you choose one.</p>'
      : !list.available ? `<p class="warn">“${esc(list.entity_id)}” is not available in Home Assistant right now.</p>`
      : `<div class="calendar list-status"><ha-icon icon="mdi:cart-outline"></ha-icon><div><strong>${esc(list.name)}</strong><small>${esc(list.entity_id)}${list.open !== null ? ` · ${list.open} open` : ""} · the panel can ${esc(can.join(", "))}</small></div></div>`;
    root.querySelector("#shopping-remove").hidden = !list;
    const save = root.querySelector("#shopping-save");
    save.disabled = this.shoppingDraft === undefined || this.shoppingDraft === (list?.entity_id || "") || !!this.savingShopping;
    save.textContent = list ? "Change list" : "Save";
    const error = root.querySelector("#shopping-error");
    error.textContent = this.shoppingError || ""; error.hidden = !this.shoppingError;
    const holder = root.querySelector("#shopping-picker");
    if (!holder.firstChild) {
      if (!(await loadForms())) { holder.innerHTML = '<p class="error">The list picker could not be loaded. Reload the page and try again.</p>'; return; }
      const picker = document.createElement("ha-selector");
      picker.hass = this._hass; picker.selector = {entity: {domain: "todo"}}; picker.label = "To-do list";
      picker.addEventListener("value-changed", (event) => {
        this.shoppingDraft = event.detail.value || ""; this.shoppingError = ""; this.renderShoppingTab();
      });
      holder.append(picker);
    }
    const picker = holder.firstChild;
    picker.value = this.shoppingDraft ?? list?.entity_id ?? "";
    picker.disabled = !!this.savingShopping;
  }
  async saveShopping(entityId) {
    if (this.savingShopping) return;
    this.savingShopping = true; this.shoppingError = ""; this.renderShoppingTab();
    const saved = await this.call("dahoam/page/shopping", {entity_id: entityId,
      message: entityId ? "Shopping list saved. The panel shows it on its next sync." : "Shopping list removed from the panel.",
      onError: (detail) => { this.shoppingError = detail; }});
    this.savingShopping = false;
    if (saved) this.shoppingDraft = undefined;
    this.renderShoppingTab();
  }
  /** Add/edit in a dialog, so the form opens where the user is and needs no scrolling. */
  async editCalendar(value, id) {
    if (!(await loadForms())) { this.error = "The calendar editor could not be loaded. Reload the page and try again."; this.render(); return; }
    const dialog = document.createElement("ha-dialog");
    dialog.headerTitle = id ? "Edit calendar" : "Add calendar";
    dialog.width = "medium";
    let data = value, saving = false;
    const form = document.createElement("ha-form");
    form.hass = this._hass; form.schema = calendarSchema(value.type, !!id); form.data = value;
    form.computeLabel = (field) => CALENDAR_LABELS[field.name] || field.name;
    form.computeHelper = (field) => ({
      url: id ? "Leave empty to keep the saved link. Saved links are never shown again." : "The calendar’s ICS (iCal) address, e.g. Google’s “Secret address in iCal format”. webcal:// links work too.",
      name: data.type === "ics" ? "" : "Optional. Defaults to the calendar’s name in Home Assistant.",
      default: "Events created on the panel go here. Checked on save: the calendar must accept new events.",
    })[field.name] || "";
    form.addEventListener("value-changed", (event) => {
      const next = {...event.detail.value};
      if (next.type !== data.type) {
        if (next.type === "ics") delete next.default;
        form.schema = calendarSchema(next.type, !!id && next.type === value.type);
      }
      data = next; form.data = next;
    });
    const error = document.createElement("ha-alert");
    error.alertType = "error"; error.hidden = true;
    const footer = document.createElement("div");
    footer.slot = "footer";
    footer.style.cssText = "display:flex;justify-content:flex-end;gap:8px;padding:16px 24px";
    const cancel = document.createElement("ha-button"), save = document.createElement("ha-button");
    cancel.appearance = "plain"; cancel.textContent = "Cancel";
    save.appearance = "accent"; save.textContent = id ? "Save" : "Add";
    cancel.onclick = () => { if (!saving) dialog.open = false; };
    save.onclick = async () => {
      if (saving) return;
      saving = save.disabled = cancel.disabled = true; error.hidden = true;
      if (data.type === "ics") save.textContent = "Checking link…";
      const saved = await this.call("dahoam/page/calendar", {calendar: data, calendar_id: id,
        message: id ? "Calendar saved. The panel receives it on its next sync." : "Calendar added. The panel shows it on its next sync.",
        onError: (detail) => { error.textContent = detail; error.hidden = false; }});
      saving = save.disabled = cancel.disabled = false; save.textContent = id ? "Save" : "Add";
      if (saved) dialog.open = false;
    };
    footer.append(cancel, save);
    dialog.append(form, error, footer);
    dialog.addEventListener("closed", () => { dialog.remove(); this.editingCalendar = null; }, {once: true});
    this.editingCalendar = dialog;
    this.shadowRoot.append(dialog);
    dialog.open = true;
  }
  async editCard(card, id) {
    const holder = this.tabPanel("display").querySelector("#card-editor");
    if (!(await loadForms())) { holder.innerHTML = '<p class="error">The card editor could not be loaded. Reload the page and try again.</p>'; return; }
    this.editingCard = {data: card, id};
    holder.innerHTML = `<div class="editor"><h3>${id ? "Edit custom card" : "New custom card"}</h3><p class="muted">Power switches between the two scenes. Dimming only adjusts lights that are on.</p><div id="form"></div><div class="actions"><ha-button appearance="accent" id="save-card" class="primary">Save card</ha-button><ha-button appearance="plain" id="cancel-card">Cancel</ha-button></div></div>`;
    const form = document.createElement("ha-form");
    form.hass = this._hass; form.schema = CARD_SCHEMA; form.data = card;
    form.computeLabel = (field) => field.title || CARD_LABELS[field.name] || field.name;
    form.computeHelper = (field) => ({areas: "All lights in these areas belong to the card.",
      room: "The panel room where the card appears.",
      relative_dimming: "Light entity ID → reviewed ETS object ID(s) for KNX brighter/darker. Leave empty to use HA brightness steps."})[field.name] || "";
    form.addEventListener("value-changed", (event) => { this.editingCard.data = event.detail.value; form.data = event.detail.value; });
    holder.querySelector("#form").append(form);
    holder.querySelector("#cancel-card").onclick = () => { this.editingCard = null; holder.innerHTML = ""; };
    holder.querySelector("#save-card").onclick = async () => {
      if (this.savingCard) return;
      const {data, id: cardId} = this.editingCard;
      const save = holder.querySelector("#save-card"), cancel = holder.querySelector("#cancel-card");
      this.savingCard = save.disabled = cancel.disabled = true;
      const saved = await this.call("dahoam/page/card", {card: data, card_id: cardId, message: cardId ? "Custom card saved." : "Custom card added."});
      this.savingCard = save.disabled = cancel.disabled = false;
      if (saved) { this.editingCard = null; holder.innerHTML = ""; }
    };
    holder.scrollIntoView({block: "nearest"});
  }

  renderKnx() {
    const s = this.state, root = this.tabPanel("knx"), p = s.project, s7 = s.s7;
    if (!root.dataset.built) {
      root.dataset.built = "1";
      root.innerHTML = `
        <div class="grid two">
          <div class="card"><h2>ETS project</h2><div id="project"></div>
            <details><summary>Import a project</summary><p class="muted">Used by all panels. Existing mappings are checked again after import.</p>
            <label>Project file (.knxproj)<input id="knxproj" type="file" accept=".knxproj"></label><label>Password (if protected)<ha-input label="Password (if protected)" accessible-label="Password (if protected)" id="knxpass" type="password" autocomplete="off"></ha-input></label>
            <div class="actions"><ha-button appearance="accent" id="import" class="primary">Import</ha-button></div></details></div>
          <div class="card"><h2>S7 device</h2><div id="s7"></div></div>
        </div>
        <div class="card" id="inventory" hidden></div>
        <div class="card"><h2>Mappings</h2><div id="mapping-editor"></div></div>`;
      root.querySelector("#import").onclick = () => this.importProject();
      this.mountEditor("knx", root.querySelector("#mapping-editor"));
    }
    this.renderInventory(root.querySelector("#inventory"), s.inventory);
    root.querySelector("#project").innerHTML = p.source ? `<p><strong>${esc(p.name || "Imported project")}</strong>${p.modified ? `<br><small class="muted">Last modified ${esc(p.modified)}</small>` : ""}</p><p class="muted">${p.source === "dahoam" ? "Imported into GVS Hass Companion." : "Read from the KNX integration. Import it here to include scene details."}</p>` : '<p class="warn">No ETS project yet. Import it to enable KNX mappings and the doorbell trigger.</p>';
    const s7Box = root.querySelector("#s7");
    if (s7.candidates.length > 1) {
      s7Box.innerHTML = `<p class="muted">Several GVS S7 devices are in the project. Choose this panel.</p><ha-select id="s7-select" label="S7 device"></ha-select><div class="actions"><ha-button appearance="plain" id="s7-save" class="primary">Save</ha-button></div>`;
      const picker = s7Box.querySelector("#s7-select");
      picker.options = s7.candidates.map(c => ({value: c.address, label: `${c.address} · ${c.name}`}));
      picker.value = this.s7Draft || s7.selected || s7.address;
      picker.addEventListener("selected", e => { picker.value = e.detail.value; this.s7Draft = e.detail.value; });
      const save = s7Box.querySelector("#s7-save");
      save.disabled = !!this.savingS7;
      save.onclick = async () => {
        this.savingS7 = save.disabled = true;
        if (await this.call("dahoam/page/s7", {address: picker.value, message: "S7 device saved."})) this.s7Draft = "";
        this.savingS7 = false; this.render();
      };
    } else {
      s7Box.innerHTML = s7.address ? `<p><strong>${esc(s7.address)}</strong> · ${esc(s7.candidates[0]?.name || "GVS S7")}</p>` : '<p class="muted">No GVS S7 detected. Import the ETS project first.</p>';
    }
  }
  renderInventory(box, inventory) {
    const request = inventory?.pending;
    box.hidden = !inventory || (!request && inventory.count > 0);
    if (box.hidden) {
      box.replaceChildren();
      delete box.dataset.inventoryView;
      return;
    }
    const revision = request?.revision || "";
    const view = `${revision}:${inventory.count > 0}`;
    if (box.dataset.inventoryView === view) return;
    box.dataset.inventoryView = view;
    box.innerHTML = request ? `<h2>Reported KNX inventory</h2>
      <p>The panel account reported ${request.objects.length} KNX ${request.objects.length === 1 ? "object" : "objects"}. Confirm the inventory belongs to this panel before using it for mapping and doorbell setup.</p>
      ${inventory.count ? "<p>Approving this report replaces the inventory currently used for mapping and doorbell setup.</p>" : ""}
      <details><summary>Review reported objects</summary><ul>${request.objects.map(object =>
        `<li>${esc(object.uid)} · ${esc(object.title || "Unnamed object")}${object.function ? ` (function ${esc(object.function)})` : ""}</li>`).join("")}</ul></details>
      <div class="actions"><ha-button appearance="accent" id="approve-inventory">Approve KNX inventory</ha-button></div>`
      : '<h2>KNX inventory</h2><p>Connect the panel and select this profile to report its KNX objects. Reports from the panel account appear here for administrator approval.</p>';
    const approve = box.querySelector("#approve-inventory");
    if (!approve) return;
    approve.onclick = async () => {
      approve.disabled = true;
      const saved = await this.call("dahoam/page/inventory_approve", {revision, message: "KNX inventory approved. Review the mapping proposals below."});
      approve.disabled = false;
      if (saved) {
        this.editors.knx?.load(true);
        this.editors.doorbell?.load();
      }
    };
  }
  async importProject() {
    const root = this.tabPanel("knx"), file = root.querySelector("#knxproj").files[0];
    if (!file) { this.error = "Choose a .knxproj file."; this.render(); return; }
    const button = root.querySelector("#import"); this.importingProject = button.disabled = true; button.textContent = "Importing…";
    let fileId = "";
    try {
      const body = new FormData(); body.append("file", file);
      const uploaded = await this._hass.fetchWithAuth("/api/file_upload", {method: "POST", body});
      if (!uploaded.ok) throw new Error("Upload failed");
      fileId = (await uploaded.json()).file_id;
      if (await this.call("dahoam/page/project", {file_id: fileId, password: root.querySelector("#knxpass").value, message: "ETS project imported. Mappings were rechecked."})) root.querySelector("#knxproj").value = "";
    } catch (error) { this.error = error.message || String(error); this.render(); }
    finally { root.querySelector("#knxpass").value = ""; this.importingProject = button.disabled = false; button.textContent = "Import"; }
  }

  renderEditorTab(tab) {
    const root = this.tabPanel(tab);
    if (!root.dataset.built) { root.dataset.built = "1"; root.innerHTML = '<div class="card"><div class="editor-host"></div></div>'; this.mountEditor(tab, root.querySelector(".editor-host")); }
  }
  renderMaintenance() {
    const s = this.state, root = this.tabPanel("maintenance");
    if (!root.dataset.built) {
      root.dataset.built = "1";
      root.innerHTML = `<div class="card"><h2>Install &amp; update</h2><div class="editor-host"></div></div>
        <div class="card"><h2>Panel access</h2><p id="account-status"></p>
          <details><summary>Allow a non-admin panel login</summary><p class="muted">Choose a regular Home Assistant user and sign in as that user on the panel. Administrators always retain access. Review any KNX inventory it reports on the KNX tab.</p>
          <ha-select id="account" label="Home Assistant user"></ha-select><div class="actions"><ha-button appearance="accent" id="account-save" class="primary" disabled>Save access</ha-button></div></details></div>
        <div class="card"><h2>Panel settings</h2><p class="muted">Adjust the display, theme, rotary knob and LEDs on the device page.</p><p id="settings-status"></p><div class="actions"><ha-button id="device-link" appearance="plain">Open device page</ha-button></div></div>`;
      this.mountEditor("maintenance", root.querySelector(".editor-host"));
      root.querySelector("#account").addEventListener("selected", event => {
        event.currentTarget.value = event.detail.value;
        this.accountDraft = event.detail.value !== this.state.account.user_id;
        root.querySelector("#account-save").disabled = !this.accountDraft || !!this.savingAccount;
      });
      root.querySelector("#account-save").onclick = async () => {
        const save = root.querySelector("#account-save");
        const select = root.querySelector("#account");
        this.savingAccount = save.disabled = true;
        select.disabled = true;
        if (await this.call("dahoam/page/account", {user_id: select.value, message: "Panel access saved."})) this.accountDraft = false;
        this.savingAccount = false; this.render();
      };
    }
    const ps = s.panel_settings || {}, status = root.querySelector("#settings-status");
    status.textContent = ps.available ? `Synced · ${ps.count} settings${ps.pending ? ` · ${ps.pending} change(s) waiting for the panel` : ""}` : s.connected ? "Waiting for panel settings. Update the panel app if they remain unavailable." : "Unavailable while the panel is offline.";
    status.className = ps.available ? "ok" : "muted";
    const link = root.querySelector("#device-link");
    if (s.device_id) link.href = `/config/devices/device/${s.device_id}`; else link.hidden = true;
    const select = root.querySelector("#account");
    const assigned = s.account.options.find(option => option.value === s.account.user_id);
    root.querySelector("#account-status").textContent = s.account.non_admin
      ? `Administrators and ${assigned?.label || s.account.name}`
      : s.account.user_id && !assigned ? "Administrators only · assigned user unavailable" : "Administrators only";
    root.querySelector("#account-save").disabled = !this.accountDraft || !!this.savingAccount;
    select.disabled = !!this.savingAccount;
    const options = [...s.account.options, ...(s.account.user_id && !assigned
      ? [{value: s.account.user_id, label: "Unknown or removed user"}] : [])];
    if (JSON.stringify(select.options) !== JSON.stringify(options)) select.options = options;
    if (!this.accountDraft && select.value !== s.account.user_id) select.value = s.account.user_id;
  }
  async mountEditor(tab, host) {
    const [file, tag] = EDITORS[tab];
    const profile = this.profile;
    try {
      await import(`/dahoam/${file}?v=${VERSION}`);
      if (!host.isConnected || profile !== this.profile) return;
      const editor = document.createElement(tag);
      if (tab === "doorbell") editor.addEventListener("open-knx-setup", () => this.navigate("knx"));
      host.append(editor); this.editors[tab] = editor;
      editor.configure(this._hass, profile);
    } catch (_) { host.innerHTML = '<p class="error">This editor could not be loaded. Reload the page.</p>'; }
  }

  styles() {
    return `<style>
      :host{display:block;min-height:100vh;background:var(--primary-background-color,#fafafa);color:var(--primary-text-color,#212121);font-family:var(--paper-font-body1_-_font-family,Roboto,sans-serif);font-size:14px;--ok:var(--success-color,#218348);--warn:var(--warning-color,#98610b);--bad:var(--error-color,#c63e3e);--accent:var(--primary-color,#03a9f4)}
      .page{max-width:1100px;margin:0 auto;padding:0 16px 32px}
      header{display:flex;align-items:center;gap:12px;height:56px}h1{font-size:20px;font-weight:400;margin:0;flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
      #menu:empty{display:none}#menu{margin-left:-8px}
      .back{margin-inline-start:-8px}
      nav{margin-bottom:24px}ha-tab-group{display:block}
      .card{display:block;padding:16px;margin-bottom:16px;min-width:0}
      .grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px}.grid .card{margin-bottom:0}.grid.two{grid-template-columns:repeat(2,minmax(0,1fr));margin-bottom:16px}
      .grid:not(.two){margin-bottom:16px}
      .card.stat{display:flex;flex-direction:column;gap:4px}.stat .label{font-size:12px;color:var(--secondary-text-color)}.stat strong{font-size:16px;font-weight:500}.stat small{color:var(--secondary-text-color);overflow-wrap:anywhere}.stat small.warn{color:var(--warn)}
      .receivers{list-style:none;padding:0;margin:0;display:grid;grid-template-columns:repeat(auto-fit,minmax(140px,1fr));gap:8px 16px}.receivers li{display:flex;flex-direction:column;gap:2px}.receivers strong{font-weight:500;font-size:13px}
      h2{font-size:16px;font-weight:500;margin:0 0 8px}h3{font-size:15px;font-weight:500;margin:0 0 4px}
      .row{display:flex;justify-content:space-between;align-items:center;gap:12px}
      .muted{color:var(--secondary-text-color)}.ok{color:var(--ok)}.warn{color:var(--warn)}.error{color:var(--bad)}.message{color:var(--ok)}[hidden]{display:none!important}
      .pill{border:1px solid currentColor;border-radius:12px;padding:3px 10px;font-size:12px;white-space:nowrap}
      .bar{height:8px;border-radius:4px;background:var(--divider-color,#e0e0e0);overflow:hidden;margin:6px 0 12px}.bar div{height:100%;background:var(--ok);border-radius:4px}
      ol.checklist{list-style:none;padding:0;margin:0}ol.checklist li{display:flex;gap:12px;align-items:center;padding:10px 0;border-top:1px solid var(--divider-color,#eee)}
      .mark{width:24px;height:24px;border-radius:50%;border:2px solid var(--divider-color,#ccc);display:inline-flex;align-items:center;justify-content:center;flex-shrink:0;font-size:13px}
      li.done .mark{background:var(--ok);border-color:var(--ok);color:#fff}li.next .mark{border-color:var(--accent)}
      .text{flex:1;min-width:0;display:flex;flex-direction:column;gap:2px}.text strong{font-weight:500}.text small{color:var(--secondary-text-color);overflow-wrap:anywhere}li.done .text strong{color:var(--secondary-text-color)}
      .actions{display:flex;gap:8px;flex-wrap:wrap;margin-top:12px}
      ul.list{list-style:none;padding:0;margin:0}ul.list li.badge-line{flex-direction:row;align-items:center;gap:8px;padding:4px 0}.badge-line .grip{cursor:grab;color:var(--secondary-text-color);flex:none}.badge-line .badge-name{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.badge-line ha-input{width:220px;flex:none}.badge-line.dragging{opacity:.4}.badge-line.drop{box-shadow:inset 0 2px 0 var(--primary-color)}ul.list li{display:flex;justify-content:space-between;align-items:center;gap:12px;padding:10px 0;border-top:1px solid var(--divider-color,#eee)}ul.list li .actions{margin:0}ul.list small{display:block;color:var(--secondary-text-color)}
      .calendar{display:flex;align-items:center;gap:12px;min-width:0}.swatch{width:14px;height:14px;border-radius:50%;flex-shrink:0}.calendar .pill{margin-left:6px;font-weight:400;padding:1px 8px;font-size:11px;vertical-align:1px}.calendar small{margin-top:3px}
      .intro{margin:4px 0 12px}.empty{display:flex;gap:16px;align-items:center;padding:16px;border:1px dashed var(--divider-color,#ddd);border-radius:12px;margin-top:12px}.empty ha-icon{color:var(--secondary-text-color);--mdc-icon-size:36px}.empty p{margin:0}
      #calendar-default ha-select{max-width:420px}#shopping-picker{max-width:520px}.list-status{margin:8px 0 12px}.list-status ha-icon{color:var(--primary-color)}.list-status small{display:block;color:var(--secondary-text-color);margin-top:2px}
      .editor{border-top:1px solid var(--divider-color,#eee);margin-top:12px;padding-top:12px}
      label{display:block;margin:10px 0 4px}select{display:block;box-sizing:border-box;width:100%;margin-top:4px;padding:10px;font:inherit;color:inherit;background:var(--card-background-color,#fff);border:1px solid var(--divider-color,#ddd);border-radius:8px}
      details summary{cursor:pointer;color:var(--accent);margin:8px 0}
      #inventory li{overflow-wrap:anywhere}
      a.panel-row{display:block;text-decoration:none;color:inherit}a.panel-row:hover{border-color:var(--accent)}a.panel-row .row .muted strong{color:var(--primary-text-color);font-weight:500}
      @media (max-width:870px){.grid{grid-template-columns:repeat(2,minmax(0,1fr))}.grid.two{grid-template-columns:1fr}}
      @media (max-width:520px){.grid{grid-template-columns:1fr}ul.list li{flex-direction:column;align-items:flex-start}}

ha-input,ha-select{display:block;width:100%;min-width:0}ha-button{max-width:100%}ha-alert{margin-block:16px}header{border-bottom:1px solid var(--divider-color)}.actions{flex-wrap:wrap}

ha-input,ha-select{margin-block:8px}
</style>`;
  }
}
if (!customElements.get("dahoam-panel")) customElements.define("dahoam-panel", DahoamPanel);
