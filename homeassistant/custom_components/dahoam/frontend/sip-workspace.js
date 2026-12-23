/** Live, per-profile SIP server editor. Passwords never come back from the panel. */
import {confirmAction} from "./ha-ui.js?v=0.1.90";

class SipWorkspace extends HTMLElement {
  configure(hass, profile) {
    this.hass = hass;
    this.profile = profile;
    const root = this.attachShadow({mode: "open"});
    root.innerHTML = `<style>
      :host{display:block}h2{font-size:20px;font-weight:500;margin:0}h3{font-weight:500}
      p{color:var(--secondary-text-color);line-height:1.5}section{border-top:1px solid var(--divider-color);margin-top:20px}
      .fields{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,240px),1fr));gap:12px}
      ha-input,ha-select{width:100%;min-width:0}label,.actions{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
      ha-alert{display:block;margin:16px 0}ha-alert[hidden]{display:none}.actions{margin-top:20px}
    </style>
    <h2>SIP server</h2>
    <p>Settings are read from the connected panel. New passwords pass through Home Assistant and are stored encrypted on the panel. Use a secure connection.</p>
    <div id="fields"></div>
    <ha-alert role="status"></ha-alert>
    <div class="actions"><ha-button appearance="accent" id="save">Save SIP settings</ha-button>
    <ha-button appearance="plain" id="reload">Reload from panel</ha-button></div>`;
    root.querySelector("#save").onclick = () => this.exchange(true);
    root.querySelector("#reload").onclick = async () => {
      if (!this.dirty || await confirmAction(this, "Unsaved changes", "Discard changes and reload from the panel?", "Reload")) this.exchange(false);
    };
    this.exchange(false);
  }

  status(type, message) {
    const alert = this.shadowRoot.querySelector("ha-alert");
    alert.setAttribute("alert-type", type);
    alert.textContent = message;
    alert.hidden = !message;
  }

  async exchange(save) {
    if (this.busy) return;
    this.busy = true;
    const root = this.shadowRoot;
    root.querySelectorAll("ha-button,ha-input,ha-select,ha-switch").forEach(el => el.disabled = true);
    this.status("info", save ? "Saving on the panel…" : "Reading from the panel…");
    try {
      const request = {type: "dahoam/page/sip", profile_id: this.profile};
      if (save) request.config = this.draft;
      const config = await this.hass.callWS(request);
      this.renderFields(config);
      this.dirty = false;
      this.status("success", save ? "SIP settings saved on the panel. Check registration on the panel." : "");
    } catch (error) {
      this.status("error", error.message || "Could not reach the panel.");
    } finally {
      this.busy = false;
      root.querySelectorAll("ha-button,ha-input,ha-select,ha-switch").forEach(el => el.disabled = false);
      root.querySelector("#save").disabled = !this.dirty;
    }
  }

  renderFields(config) {
    const root = this.shadowRoot, holder = root.querySelector("#fields");
    holder.replaceChildren();
    this.draft = config;
    const section = (heading, hint) => {
      const box = document.createElement("section");
      box.innerHTML = `<h3>${heading}</h3><div class="fields"></div><p>${hint}</p>`;
      holder.append(box);
      return box.querySelector(".fields");
    };
    const field = (box, data, key, label, type = "text") => {
      const toggle = typeof data[key] === "boolean", select = key === "transport";
      const el = document.createElement(toggle ? "ha-switch" : select ? "ha-select" : "ha-input");
      el.setAttribute("aria-label", label);
      const change = value => {
        data[key] = value;
        this.dirty = true;
        root.querySelector("#save").disabled = this.busy;
      };
      if (toggle) {
        const wrapper = document.createElement("label");
        wrapper.append(el, label);
        box.append(wrapper);
        el.checked = data[key];
        el.onchange = () => change(el.checked);
        return;
      }
      el.label = label;
      if (select) {
        el.options = ["UDP", "TCP", "TLS"].map(value => ({value, label: value}));
        el.addEventListener("selected", e => change(el.value = e.detail.value));
      } else {
        el.type = type;
        el.setAttribute("autocomplete", type === "password" ? "new-password" : "off");
        el.oninput = () => change(type === "number" ? Number(el.value) : type === "password" ? el.value : el.value.trim());
      }
      el.value = String(data[key]);
      box.append(el);
    };
    field(holder, config, "enabled", "Enable SIP");
    config.accounts.forEach((account, index) => {
      const saved = account.has_password;
      delete account.has_password;
      Object.assign(account, {password: "", clear_password: false});
      const box = section(`Account ${index + 1}`, saved
        ? "Leave the password blank to keep it. Re-enter or clear it when changing the server or login."
        : "Turn off registration for a direct SIP identity.");
      field(box, account, "enabled", "Enable account");
      field(box, account, "register", "Register with server");
      field(box, account, "name", "Display name");
      field(box, account, "domain", "Domain or registrar");
      field(box, account, "port", "Server port", "number");
      field(box, account, "transport", "Transport");
      field(box, account, "username", "Username");
      field(box, account, "password", saved ? "New password" : "Password", "password");
      if (saved) field(box, account, "clear_password", "Clear saved password");
      field(box, account, "auth_user", "Authentication username");
      field(box, account, "realm", "Realm");
      field(box, account, "proxy", "Outbound proxy (host or host:port)");
      field(box, account, "expires", "Registration interval (seconds)", "number");
    });
    const network = section("Network", "Use different local ports when TCP and TLS are both active.");
    field(network, config, "local_port", "Local UDP/TCP port", "number");
    field(network, config, "local_tls_port", "Local TLS port", "number");
    field(network, config, "stun", "STUN server (host or host:port)");
    field(network, config, "ice", "Enable ICE");
  }
}
customElements.define("dahoam-sip-workspace", SipWorkspace);
