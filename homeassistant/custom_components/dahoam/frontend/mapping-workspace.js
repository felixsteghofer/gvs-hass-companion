/* KNX mapping editor on the selected panel's settings page. */
const esc = (value) => String(value ?? "").replace(/[&<>"']/g, (c) => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"})[c]);
const ga = (values) => values.length ? values.map((v) => `${v >> 11}/${(v >> 8) & 7}/${v & 255}`).join(", ") : "—";
const proposal = (c, uid) => c.exceptions ? {entity_id:c.entity_id,uid,fingerprint:c.fingerprint,exceptions:c.exceptions}
  : {entity_id:c.entity_id,uid,fingerprint:c.fingerprint};
const matchLabel = (c, selected) => {
  if (c.approved) return c.exceptions ? "Approved in HA · with exceptions" : "Approved in HA";
  const extra = [c.renew ? "renews the saved approval" : "", c.adds_to_panel ? "adds it to the panel" : ""].filter(Boolean).join(" · ");
  if (selected) return "Selected" + (extra ? " · " + extra : " for submission");
  if (c.renew) return "Approval outdated · select to renew";
  if (c.exceptions && c.can_approve) return "Match with exceptions · select to approve";
  if (c.status === "exact") return c.adds_to_panel ? "Exact match · not on the panel yet" : "Exact address match";
  return "Partial / conflicting match";
};
const labels = {ready:"Ready", selected:"Selected", attention:"Needs attention", unresolved:"No proposal", approved:"Approved in HA"};

class DahoamMappingWorkspace extends HTMLElement {
  constructor() {
    super(); this.attachShadow({mode:"open"});
    this.selected = new Map(); this.revoked = new Set(); this.filter = "all"; this.query = ""; this.sequence = 0; this.unsubscribers = [];
  }
  get dirty() { return this.selected.size + this.revoked.size > 0; }
  discardDraft() { return this.load(false); }
  configure(hass, profileId) { this.profileId=profileId; this.hass=hass; }
  set hass(value) { this._hass = value; if (this.isConnected && this.profileId && !this.started) this.start(); }
  get hass() { return this._hass; }
  connectedCallback() { if (this.hass && this.profileId && !this.started) this.start(); }
  disconnectedCallback() {
    clearTimeout(this.refreshTimer);
    for (const unsubscribe of this.unsubscribers) unsubscribe(); this.unsubscribers = []; this.started = false; ++this.sequence;
  }
  async start() {
    this.started = true; this.renderShell();
    try {
      await this.load();
      for (const type of ["entity_registry_updated","device_registry_updated","area_registry_updated","config_entry_changed"]) {
        const unsub = await this.hass.connection.subscribeEvents((event) => {
          if (type === "config_entry_changed" && event.data?.entry_id !== this.profileId) return;
          clearTimeout(this.refreshTimer); this.refreshTimer = setTimeout(() => { if (this.saving) this.refreshNeeded = true; else this.load(true); },500);
        },type);
        if (!this.isConnected) unsub(); else this.unsubscribers.push(unsub);
      }
    } catch (error) { this.error = error.message || String(error); this.renderShell(); }
  }
  async load(keep=true) {
    const sequence = ++this.sequence; this.loading = true; this.error = ""; if (!keep) this.message = "";
    if (!keep) { this.selected.clear(); this.revoked.clear(); }
    if (!this.shadowRoot.getElementById("objects")) this.renderShell(); else this.renderFooter();
    try {
      const data = await this.hass.callWS({type:"dahoam/mapping/get",profile_id:this.profileId,revocations:[...this.revoked]});
      if (sequence !== this.sequence) return;
      this.data = data;
      if(!this.focusUid)this.focusUid=data.objects.find(object=>object.status==="ready")?.uid;
      const candidates = new Map(data.objects.flatMap((o) => o.candidates).map((c) => [c.key,c]));
      let dropped = 0;
      for (const [key, selected] of this.selected) {
        const next = candidates.get(key);
        if (!next?.can_approve || next.fingerprint !== selected.fingerprint) { this.selected.delete(key); dropped++; }
      }
      if (dropped) this.message = "Some selected proposals changed or became incompatible and were cleared. Review the updated evidence.";
      this.loading = false;
      if (!this.shadowRoot.getElementById("objects")) this.renderShell();
      else { this.renderHeader(); this.renderObjects(); this.renderFooter(); }
    } catch (error) {
      if (sequence !== this.sequence) return;
      this.loading = false; this.error = error.message || String(error); this.renderFooter();
    }
  }
  toggle(candidate, checked) {
    if (this.saving || this.loading || !candidate.can_approve) return;
    if (checked && this.revoked.has(candidate.entity_id) && this.data.objects.find((o)=>o.uid===candidate.uid)?.saved.some((s)=>s.entity_id===candidate.entity_id)) {
      this.revoked.delete(candidate.entity_id); this.load(true); return;
    }
    if (checked) {
      for (const [key, proposal] of this.selected) if (proposal.uid === candidate.uid || proposal.entity_id === candidate.entity_id) this.selected.delete(key);
      this.selected.set(candidate.key,proposal(candidate,candidate.uid));
    } else this.selected.delete(candidate.key);
    this.message = ""; this.renderHeader(); this.renderObjects(); this.renderFooter();
  }
  status(object) { return object.saved.some((s)=>s.removing) || [...this.selected.values()].some((p) => p.uid === object.uid) ? "selected" : object.status; }
  async submit() {
    if (!this.dirty || this.saving || this.loading || this.error) return;
    this.saving = true; ++this.sequence; this.error = ""; this.renderFooter(); this.renderObjects();
    const approved = this.selected.size, removed = this.revoked.size;
    try {
      this.data = await this.hass.callWS({type:"dahoam/mapping/submit",profile_id:this.profileId,revision:this.data.revision,
        proposals:[...this.selected.values()],revocations:[...this.revoked]});
      this.selected.clear(); this.revoked.clear();
      this.message = `${approved} mapping${approved === 1 ? "" : "s"} approved${removed ? `; ${removed} approval${removed === 1 ? "" : "s"} removed` : ""}. Saved in Home Assistant.`;
      this.filter = "all";
    } catch (error) { this.error = error.message || String(error); }
    this.saving = false; this.renderHeader(); this.renderObjects(); this.renderFooter();
    if (this.refreshNeeded) { this.refreshNeeded = false; await this.load(true); }
  }
  renderShell() {
    this.shadowRoot.innerHTML = `<style>${styles}</style>
      <main>${this.data ? `<section class="toolbar"><div class="top-line"><div id="detection"></div><ha-button appearance="plain" id="refresh">Refresh</ha-button></div><ha-select id="status-filter" class="status-filter" aria-label="Filter mappings"></ha-select><div id="counts" class="counts" role="group" aria-label="Filter mappings"></div><div class="tools"><ha-input id="search" type="search" accessible-label="Search mappings" placeholder="Search objects, entities, rooms or issues…" aria-label="Search mappings"></ha-input><ha-button appearance="plain" id="select-ready">Select ready proposals</ha-button></div><div id="summary" class="hint"></div></section>
      <div class="review-layout"><nav id="object-list" aria-label="KNX objects"></nav><section class="review-detail" aria-label="Mapping comparison"><div class="review-navigation"><ha-select id="object-picker" aria-label="KNX object"></ha-select><span id="visible-count" class="hint"></span><ha-button appearance="plain" id="previous-object" aria-label="Previous object">← Previous</ha-button><ha-button appearance="plain" id="next-object" aria-label="Next object">Next →</ha-button></div><div id="objects" aria-live="polite"></div></section></div>` : `<section class="empty">Loading KNX mappings…</section>`}
      </main><footer><div><div id="status" role="status"></div></div><div class="actions"><ha-button appearance="plain" id="discard">Clear selections</ha-button><ha-button appearance="accent" id="submit" class="primary">Submit mappings (0)</ha-button></div></footer>`;
    if (this.data) {
      const search=this.shadowRoot.getElementById("search");search.value=this.query;
      this.shadowRoot.getElementById("status-filter").addEventListener("selected", event => { this.filter=event.detail.value; this.renderHeader(); this.renderObjects(); });
      this.shadowRoot.getElementById("object-picker").addEventListener("selected", event => this.showObject(event.detail.value));
      search.oninput=()=>{this.query=search.value;this.renderObjects();};
      this.shadowRoot.getElementById("refresh").onclick=()=>this.load(true);
      this.shadowRoot.getElementById("select-ready").onclick=()=>{
        for(const object of this.visibleObjects()) {
          if(object.saved.some((s)=>s.removing))continue;
          // Exceptions need an explicit per-mapping decision; bulk selection skips them.
          const compatible=object.candidates.filter((c)=>c.can_approve&&!c.approved&&!c.exceptions);
          if(compatible.length===1) {
            const c=compatible[0];
            if(![...this.selected.values()].some((p)=>p.entity_id===c.entity_id||p.uid===object.uid)) this.selected.set(c.key,proposal(c,object.uid));
          }
        }
        this.renderHeader();this.renderObjects();this.renderFooter();
      };
      this.renderHeader();this.renderObjects();
    }
    this.shadowRoot.getElementById("discard").onclick=()=>this.discardDraft();
    this.shadowRoot.getElementById("submit").onclick=()=>this.submit();
    this.renderFooter();
  }
  renderHeader() {
    if (!this.data||!this.shadowRoot.getElementById("counts")) return;
    const counts={};for(const object of this.data.objects){const status=this.status(object);counts[status]=(counts[status]||0)+1;}
    const buttons=[["all",`All ${this.data.objects.length}`],...Object.entries(labels).map(([key,label])=>[key,`${label} ${counts[key]||0}`])];
    const picker=this.shadowRoot.getElementById("status-filter");
    picker.options=buttons.map(([value,label])=>({value,label})); picker.value=this.filter;

    const container=this.shadowRoot.getElementById("counts");
    container.innerHTML=buttons.map(([key,label])=>`<ha-button data-filter="${key}" appearance="${this.filter===key?"accent":"plain"}" aria-pressed="${this.filter===key}">${label}</ha-button>`).join("");
    for(const button of container.querySelectorAll("ha-button,button"))button.onclick=()=>{this.filter=button.dataset.filter;this.renderHeader();this.renderObjects();};
    const detection=this.data.detection;
    this.shadowRoot.getElementById("detection").textContent=detection.address ? `ETS S7 ${detection.address} · ${detection.status==="automatic"?"automatically detected":"selected device"}` : this.data.status_message || "No S7 detected";
    this.shadowRoot.getElementById("summary").textContent=this.data.status_message||"";
  }
  visibleObjects() {
    const terms=this.query.toLocaleLowerCase().trim().split(/\s+/).filter(Boolean);
    return this.data.objects.filter((object)=>(this.filter==="all"||this.status(object)===this.filter)&&terms.every((term)=>`${object.uid} ${object.name} ${object.issues.join(" ")} ${object.candidates.map((c)=>`${c.name} ${c.entity_id} ${c.area} ${c.device} ${c.issues.join(" ")}`).join(" ")}`.toLocaleLowerCase().includes(term)));
  }
  showObject(uid, focusList=false) {
    this.focusUid=uid;this.renderObjects();
    this.shadowRoot.getElementById("objects").scrollTop=0;
    const node=[...this.shadowRoot.querySelectorAll("[data-review]")].find(node=>node.dataset.review===uid);
    if(focusList)node?.focus({preventScroll:true});
    const list=this.shadowRoot.getElementById("object-list");
    if(node&&list.clientHeight) {
      const row=node.getBoundingClientRect(),bounds=list.getBoundingClientRect();
      if(row.top<bounds.top)list.scrollTop+=row.top-bounds.top;
      else if(row.bottom>bounds.bottom)list.scrollTop+=row.bottom-bounds.bottom;
    }
  }
  renderObjects() {
    const container=this.shadowRoot.getElementById("objects");if(!container||!this.data)return;
    const focused=this.shadowRoot.activeElement,focusKey=focused?.dataset.candidate,focusRemoval=focused?.dataset.remove;
    const objects=this.visibleObjects();
    const current=objects.find(object=>object.uid===this.focusUid)||objects[0];
    this.focusUid=current?.uid;
    const index=objects.indexOf(current);
    this.shadowRoot.getElementById("visible-count").textContent=objects.length?`Object ${index+1} of ${objects.length}${objects.length!==this.data.objects.length?` matching · ${this.data.objects.length} total`:""}`:"No matching objects";
    const list=this.shadowRoot.getElementById("object-list");
    list.innerHTML=objects.map(object=>{
      const status=this.status(object),target=object.candidates.find(candidate=>this.selected.has(candidate.key))?.name||object.saved[0]?.name||object.candidates[0]?.name;
      const state=status==="selected"?(object.saved.some(saved=>saved.removing)?"Removal pending":"Approval pending"):labels[status]||status;
      return `<button class="review-item ${status}" data-review="${esc(object.uid)}" aria-current="${object.uid===this.focusUid}" tabindex="${object.uid===this.focusUid?0:-1}"><span class="review-item-top"><span>KNX ${esc(object.uid)}</span><span>${esc(state)}</span></span><strong>${esc(object.name)}</strong><small>${esc(target?`→ ${target}`:object.kind||"No HA proposal")}</small></button>`;
    }).join("");
    for(const button of list.querySelectorAll("[data-review]")) {
      button.onclick=()=>this.showObject(button.dataset.review,true);
      button.onkeydown=event=>{
        const position=objects.findIndex(object=>object.uid===button.dataset.review);
        const next=event.key==="ArrowDown"?position+1:event.key==="ArrowUp"?position-1:event.key==="Home"?0:event.key==="End"?objects.length-1:null;
        if(next!==null) { event.preventDefault();this.showObject(objects[Math.max(0,Math.min(next,objects.length-1))].uid,true); }
      };
    }
    const picker=this.shadowRoot.getElementById("object-picker");
    picker.options=objects.map(object=>({value:object.uid,label:`${object.uid} · ${object.name} · ${labels[this.status(object)]}`})); picker.value=this.focusUid;
    picker.disabled=!objects.length;
    const previous=this.shadowRoot.getElementById("previous-object"),next=this.shadowRoot.getElementById("next-object");
    previous.disabled=index<=0;next.disabled=index<0||index>=objects.length-1;
    previous.onclick=()=>this.showObject(objects[index-1].uid);next.onclick=()=>this.showObject(objects[index+1].uid);
    container.innerHTML=(current?[current]:[]).map((object)=>{
      const status=this.status(object);
      const saving=this.saving||this.loading;
      const selected=object.candidates.filter(candidate=>this.selected.has(candidate.key));
      const removing=object.saved.some(saved=>saved.removing);
      const targets=selected.length?selected.map(candidate=>candidate.name):object.saved.length?object.saved.map(saved=>saved.name):object.candidates.map(candidate=>candidate.name);
      const preview=targets.length?`→ ${targets.slice(0,2).join(" · ")}${targets.length>2?` · +${targets.length-2} more`:""}`:"No HA proposal";
      const issue=[...object.issues,...object.candidates.flatMap(candidate=>candidate.issues)][0];
      const badge=status==="selected"?(removing&&selected.length?"Replacement pending":removing?"Removal pending":"Approval pending"):labels[status]||status;
      return `<article class="object ${status}" data-uid="${esc(object.uid)}"><div class="object-head"><div class="object-title"><span class="uid">KNX ${esc(object.uid)} · ${esc(object.kind || "KNX module object")}</span><h2>${esc(object.name)}</h2><div class="target-preview">${esc(preview)}</div>${issue&&(status==="attention"||status==="unresolved")?`<small class="issue-preview">${esc(issue)}</small>`:""}</div><span class="badge ${status}">${esc(badge)}</span></div>
      ${object.ets_name ? `<div class="module-note hint">ETS name · ${object.module_name ? `Panel module: ${esc(object.module_name)}` : "panel module reports no name"}</div>` : ""}
      ${object.issues.length?`<ul class="issues object-issues">${object.issues.map((issue)=>`<li>${esc(issue)}</li>`).join("")}</ul>`:""}
      ${object.saved.map((saved)=>`<div class="saved"><span>${saved.removing?"Approval removal selected":saved.valid?"Saved approval":"Saved approval needs review"}: <strong>${esc(saved.name)}</strong><small>${esc(saved.entity_id)}</small></span><ha-button appearance="plain" data-remove="${esc(saved.entity_id)}" ${saving?"disabled":""}>${saved.removing?"Undo removal":"Remove approval"}</ha-button></div>`).join("")}
      ${object.candidates.map((candidate)=>{
        const selected=this.selected.has(candidate.key),disabled=saving||!candidate.can_approve||candidate.approved;
        return `<div class="candidate"><div class="proposal"><label class="candidate-choice"><ha-checkbox data-candidate="${esc(candidate.key)}" data-uid="${esc(object.uid)}" ${selected||candidate.approved?"checked":""} ${disabled?"disabled":""} aria-label="Approve ${esc(object.uid)} to ${esc(candidate.name)}"></ha-checkbox><span><strong>${esc(candidate.name)}</strong><small>${esc(candidate.entity_id)}</small><span class="location">${esc([candidate.area,candidate.device].filter(Boolean).join(" · "))}</span></span></label><span class="match ${candidate.status}">${matchLabel(candidate,selected)}</span></div>
        <div class="evidence"><table><thead><tr><th>Function</th><th>KNX</th><th>Home Assistant</th><th><span class="sr-only">Comparison</span></th></tr></thead><tbody>${candidate.addresses.map((a)=>`<tr class="${a.match?"match":"different"}"><td>${esc(a.label)}</td><td><code>${esc(ga(a.knx))}</code></td><td><code>${esc(ga(a.ha))}</code></td><td aria-label="${a.match?"Match":"Different or missing"}">${a.match?"✓":"≠"}</td></tr>`).join("")}</tbody></table></div>
        <div class="compatibility">${candidate.scene_number?`<p>Scene number (1–64): S7 <strong>${esc(candidate.scene_number.knx??"Missing ETS parameters")}</strong> · Home Assistant <strong>${esc(candidate.scene_number.ha??"Unknown")}</strong></p>`:""}${candidate.issues.length?`<strong>${candidate.exceptions&&candidate.can_approve?"Differences left out by this approval":"Needs attention"}</strong><ul class="issues">${candidate.issues.map((issue)=>`<li>${esc(issue)}</li>`).join("")}</ul>`:`<span class="compatible">✓ Compatible</span>`}${candidate.exceptions?`<p class="exceptions"><strong>Approve without:</strong> ${esc(candidate.exception_labels.join(", "))}.</p>`:""}${candidate.adds_to_panel?'<p class="hint">Not on the panel yet: approving also adds this entity to the panel’s entities.</p>':""}</div></div>`;
      }).join("")}
      ${!object.candidates.length?'<div class="no-proposal">No proposal can be submitted for this object yet.</div>':""}</article>`;
    }).join("")||'<section class="empty">No KNX objects match this view.<br><ha-button appearance="plain" id="reset-filters">Clear search and filters</ha-button></section>';
    const reset=container.querySelector("#reset-filters");if(reset)reset.onclick=()=>{
      this.query="";this.filter="all";this.shadowRoot.getElementById("search").value="";this.renderHeader();this.renderObjects();
    };
    const candidates=new Map(this.data.objects.flatMap((object)=>object.candidates.map((c)=>[c.key,{...c,uid:object.uid}])));
    for(const checkbox of container.querySelectorAll("[data-candidate]"))checkbox.onchange=()=>this.toggle(candidates.get(checkbox.dataset.candidate),checkbox.checked);
    for(const button of container.querySelectorAll("[data-remove]"))button.onclick=()=>{
      if(this.saving||this.loading)return;
      const eid=button.dataset.remove;
      if(this.revoked.has(eid))this.revoked.delete(eid);else this.revoked.add(eid);
      for(const [key,proposal]of this.selected)if(proposal.entity_id===eid)this.selected.delete(key);
      this.load(true);
    };
    this.updateReadyButton();
    if(focusKey||focusRemoval) {
      const target=[...container.querySelectorAll("[data-candidate],[data-remove]")].find(node=>focusKey?node.dataset.candidate===focusKey:node.dataset.remove===focusRemoval);
      if (target) Promise.resolve(target.updateComplete).then(() => {
        if(target.isConnected) target.focus({preventScroll:true});
      });
    }
  }
  updateReadyButton() {
    const button=this.shadowRoot.getElementById("select-ready");if(!button)return;
    const available=this.data&&this.visibleObjects().some(object=>{
      if(object.saved.some(saved=>saved.removing))return false;
      const candidates=object.candidates.filter(candidate=>candidate.can_approve&&!candidate.approved);
      return candidates.length===1&&![...this.selected.values()].some(selected=>selected.uid===object.uid||selected.entity_id===candidates[0].entity_id);
    });
    button.disabled=!!(!available||this.saving||this.loading||this.error);
    button.title="Select ready proposals from the objects matching the current search and filter.";
  }
  renderFooter() {
    const element=this.shadowRoot.getElementById("status");if(!element)return;
    element.textContent=this.error|| (this.saving?"Submitting mappings…":this.loading?"Refreshing evidence…":this.message||`${this.selected.size} mapping${this.selected.size===1?"":"s"} selected${this.revoked.size?` · ${this.revoked.size} approval removal${this.revoked.size===1?"":"s"}`:""}`);
    element.className=this.error?"error":"";
    const button=this.shadowRoot.getElementById("submit");button.textContent=`Submit mappings (${this.selected.size+this.revoked.size})`;button.disabled=!!(!this.dirty||this.saving||this.loading||this.error);
    this.shadowRoot.getElementById("discard").disabled=!!(!this.dirty||this.saving);
    this.updateReadyButton();
    const refresh=this.shadowRoot.getElementById("refresh");if(refresh)refresh.disabled=!!(this.saving||this.loading);
    this.dispatchEvent(new CustomEvent("workspace-state-changed",{bubbles:true,composed:true}));
  }
}

const styles=`
:host{container-type:inline-size;display:block;min-width:0;color:var(--primary-text-color,#202124);font-family:var(--paper-font-body1_-_font-family,Roboto,Arial,sans-serif);font-size:14px}*{box-sizing:border-box}main{min-width:0}h2{font-size:18px;font-weight:500;margin:5px 0}p{line-height:1.5;color:var(--secondary-text-color,#62676f)}small,.hint{display:block;font-size:12px;line-height:1.5;color:var(--secondary-text-color,#62676f)}.toolbar{margin-bottom:20px}.object,.empty{border:1px solid var(--divider-color,#ddd);border-radius:12px;background:var(--card-background-color,#fff);margin-bottom:16px}.top-line{display:flex;align-items:center;justify-content:space-between;gap:12px;font-size:12px;color:var(--secondary-text-color,#62676f)}.top-line ha-button{flex-shrink:0}.counts{display:none;flex-wrap:wrap;gap:7px;margin:16px 0}.tools{display:flex;flex-direction:column;align-items:stretch;gap:10px;margin-bottom:12px}.tools ha-button{align-self:flex-start}.object{overflow:hidden}.object-title{flex:1;min-width:0}.target-preview{font-size:13px;color:var(--secondary-text-color,#62676f);overflow-wrap:anywhere}.issue-preview{margin-top:6px;color:var(--warning-color,#98610b);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}.module-note{padding:0 16px 12px}.object{margin-bottom:10px}#visible-count{margin-top:8px}#reset-filters{margin-top:12px}.object-head{display:flex;justify-content:space-between;align-items:start;gap:12px;padding:16px}.uid{font-size:12px;color:var(--secondary-text-color,#62676f);font-weight:500}.badge{border:1px solid var(--divider-color,#ddd);border-radius:14px;padding:5px 9px;font-size:11px;white-space:nowrap}.badge.ready,.compatible{color:var(--success-color,#218348)}.badge.selected{background:var(--primary-color,#03a9f4);border-color:var(--primary-color,#03a9f4);color:var(--text-primary-color,#fff)}.badge.attention,.issues{color:var(--warning-color,#98610b)}.candidate{display:grid;grid-template-columns:1fr;gap:16px;border-top:1px solid var(--divider-color,#eee);padding:16px}.candidate-choice{display:flex;gap:12px;align-items:start;cursor:pointer;min-height:44px}.candidate-choice strong{font-weight:500}.candidate-choice small{font-size:12px;overflow-wrap:anywhere;margin-top:5px}.location{display:block;font-size:12px;margin-top:8px;color:var(--secondary-text-color,#62676f)}.match{font-size:12px}.proposal>.match{display:block;margin:10px 0 0 33px;color:var(--secondary-text-color,#62676f)}.compatibility{font-size:12px;line-height:1.5}.compatibility>strong{font-weight:500}.issues{padding-left:18px;margin:5px 0;line-height:1.5;font-size:12px}.issues li{margin:5px 0}.exceptions{margin:8px 0;padding:8px 10px;border-radius:8px;background:var(--secondary-background-color,#f3f4f6);color:var(--primary-text-color,#202124)}.object-issues{margin:0 16px 16px 18px}.evidence{overflow:auto}table{width:100%;border-collapse:collapse;text-align:left;font-size:12px}th{font-weight:500;color:var(--secondary-text-color,#62676f);padding-bottom:8px}td{padding:7px 5px 7px 0;border-top:1px solid var(--divider-color,#eee)}td code{font-size:12px;white-space:nowrap}.different{color:var(--error-color,#c63e3e)}td:last-child{font-size:14px;text-align:right}.saved{display:flex;justify-content:space-between;gap:12px;align-items:start;border-top:1px solid var(--divider-color,#eee);padding:12px 16px;font-size:12px;color:var(--secondary-text-color,#62676f)}.saved small{overflow-wrap:anywhere}.saved ha-button{font-size:12px;flex-shrink:0;max-width:125px}.no-proposal{padding:0 16px 16px;color:var(--secondary-text-color,#62676f);font-size:12px}.empty{padding:24px;text-align:center}footer{position:sticky;bottom:0;z-index:1;background:var(--card-background-color,#fff);box-shadow:0 -4px 12px #0001;border-top:1px solid var(--divider-color,#ddd);padding:12px 0;display:flex;flex-direction:column;gap:10px}footer small{margin-top:5px;font-size:11px}.actions{display:flex;gap:8px}.actions ha-button{flex:1}.error{color:var(--error-color,#c63e3e)}.sr-only{position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0,0,0,0)}#summary:empty{display:none}.review-layout{min-width:0}#object-list{display:none}.review-navigation{position:sticky;top:0;z-index:2;background:var(--card-background-color,#fff);display:flex;flex-wrap:wrap;align-items:center;gap:8px;margin-bottom:12px}#visible-count{flex:1;min-width:100px}.review-detail{min-width:0}#objects{min-width:0}.review-item{width:100%;text-align:left;border:0;border-bottom:1px solid var(--divider-color,#ddd);border-inline-start:3px solid transparent;border-radius:0;padding:12px;background:transparent}.review-item[aria-current=true]{border-inline-start-color:var(--primary-color,#03a9f4);background:var(--secondary-background-color,#eee)}.review-item-top{display:flex;justify-content:space-between;gap:8px;font-size:10px;color:var(--secondary-text-color,#62676f);margin-bottom:7px}.review-item strong{font-size:13px;font-weight:500;display:block;overflow-wrap:anywhere}.review-item small{font-size:11px;margin-top:5px;overflow-wrap:anywhere}.review-item.selected .review-item-top{color:var(--primary-color,#03a9f4)}
@container(min-width:850px){#object-picker,.status-filter{display:none}.counts{display:flex}.review-layout{display:grid;grid-template-columns:250px minmax(0,1fr);gap:16px;height:clamp(260px,calc(100dvh - 640px),560px)}#object-list{position:relative;display:block;overflow:auto;min-height:0;border:1px solid var(--divider-color,#ddd);border-radius:10px}.review-detail{display:flex;flex-direction:column;min-height:0}#objects{flex:1;min-height:0;overflow:auto}.candidate{grid-template-columns:minmax(160px,.85fr) minmax(230px,1.2fr)}.compatibility{grid-column:1/-1}.tools{flex-direction:row;align-items:center}.tools ha-button{flex-shrink:0}footer{position:relative;flex-direction:row;align-items:center;justify-content:space-between;gap:20px}.actions{flex-shrink:0}.actions ha-button{flex:auto}}


ha-input,ha-select{display:block;width:100%;min-width:0}ha-button{max-width:100%}.actions{flex-wrap:wrap}

.status-filter{margin:12px 0}ha-input{flex:1}ha-checkbox{flex-shrink:0}.review-item{font:inherit;color:inherit;cursor:pointer;min-height:48px}.review-item:focus-visible{outline:2px solid var(--primary-color);outline-offset:-2px}
`;

if(!customElements.get("dahoam-mapping-workspace"))customElements.define("dahoam-mapping-workspace",DahoamMappingWorkspace);
