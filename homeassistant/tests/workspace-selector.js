/* Legacy dialog host retained only for isolated editor tests. Production uses panel.js. */
const VERSION = new URL(import.meta.url).searchParams.get("v") || "dev";
const VIEWS = {
  mapping: ["mapping-workspace.js", "dahoam-mapping-workspace"],
  bell: ["bell-workspace.js", "dahoam-bell-workspace"],
  deployment: ["deployment-workspace.js", "dahoam-deployment-workspace"],
};
const modules = {};
const loadView = (view) => modules[view] ||= import(`./${VIEWS[view][0]}?v=${VERSION}`);

class DahoamWorkspaceSelector extends HTMLElement {
  constructor() {
    super();
    this.attachShadow({mode:"open"});
    this.onUnload = (event) => { if (this.pending) { event.preventDefault(); event.returnValue=""; } };
    this.addEventListener("workspace-state-changed", (event) => {
      event.stopPropagation();
      if(!this.pending) { const alert=this.shadowRoot.querySelector('[role="alert"]'); if(alert)alert.hidden=true; }
      this.dispatchEvent(new CustomEvent("value-changed", {detail:{value:this.pending},bubbles:true,composed:true}));
    });
  }
  set hass(value) { this._hass=value; this.update(); }
  get hass() { return this._hass; }
  set selector(value) { this._selector=value; this.update(); }
  get selector() { return this._selector; }
  set disabled(value) { this._disabled=value; if(this.workspace)this.workspace.inert=!!value; }
  get disabled() { return this._disabled; }
  get pending() { return !!(this.workspace?.dirty || this.workspace?.saving || this.workspace?.busy); }
  connectedCallback() { window.addEventListener("beforeunload",this.onUnload); this.update(); }
  disconnectedCallback() { window.removeEventListener("beforeunload",this.onUnload); this.restoreDialogWidth(); }
  restoreDialogWidth() {
    if(this.dialog) { this.dialog.width=this.previousDialogWidth; this.dialog=null; }
  }
  updateDialogWidth(view) {
    if(view!=="mapping") { this.restoreDialogWidth(); return; }
    if(this.dialog)return;
    // Follow only this field's composed ancestors to HA's containing dialog.
    // Its public width preset keeps HA's own viewport and mobile constraints.
    for(let node=this;node;node=node.getRootNode()?.host) {
      const dialog=node.closest("ha-dialog");
      if(dialog) {
        this.dialog=dialog;this.previousDialogWidth=dialog.width;
        dialog.width="large";return;
      }
    }
  }
  update() {
    const config=this.selector?.dahoam_workspace;
    if(!this.isConnected || !this.hass || !config)return;
    this.updateDialogWidth(config.view);
    const key=`${config.profile_id}:${config.view}`;
    if(this.key!==key) {
      this.key=key;
      this.workspace=null;
      this.shadowRoot.innerHTML='<style>:host{display:block;min-width:0}p{color:var(--error-color,#c63e3e);line-height:1.5}p[hidden]{display:none}</style><p role="alert" hidden></p>';
      const view=VIEWS[config.view]?config.view:"mapping";
      loadView(view).then(()=>{
        if(this.key!==key)return;
        this.workspace=document.createElement(VIEWS[view][1]);
        this.shadowRoot.append(this.workspace);
        this.workspace.configure(this.hass,config.profile_id);
        this.workspace.inert=!!this.disabled;
      }).catch(()=>{
        if(this.key!==key)return;
        delete modules[view];
        const alert=this.shadowRoot.querySelector('[role="alert"]');
        if(alert) { alert.hidden=false; alert.textContent="The Dahoam editor could not be loaded. Reload the page and try again."; }
      });
      return;
    }
    if(this.workspace) { this.workspace.hass=this.hass; this.workspace.inert=!!this.disabled; }
  }
  reportValidity() {
    const alert=this.shadowRoot.querySelector('[role="alert"]');
    const valid=!!this.workspace && !this.pending;
    if(alert) { alert.hidden=valid; alert.textContent="Save or discard your changes and wait for any save to finish before returning to panel settings."; }
    if(!valid)alert?.scrollIntoView({block:"nearest"});
    return valid;
  }
}

if(!customElements.get("ha-selector-dahoam_workspace"))customElements.define("ha-selector-dahoam_workspace",DahoamWorkspaceSelector);
