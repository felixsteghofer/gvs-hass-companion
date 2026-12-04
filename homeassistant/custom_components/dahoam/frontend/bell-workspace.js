/* Panel-local bell configuration. Saving never plays audio or sends KNX writes. */
const esc = (v) => String(v ?? "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"})[c]);
const ga = a => a < 0 ? "Unassigned" : `${a >> 11}/${(a >> 8) & 7}/${a & 255}`;
const ROOT = "media-source://media_source";
const TRIGGER_HELP = {
  knx_not_loaded: "Set up the KNX integration under Settings → Devices & services to make doorbell triggers available.",
  ets_project_missing: "Import the panel’s ETS project on the KNX tab to find its receive objects.",
  s7_device_missing: "The ETS project has no recognized GVS Smart Touch S7. Check or replace the project on the KNX tab.",
  s7_device_ambiguous: "Choose this panel under S7 device on the KNX tab.",
  knx_version_unsupported: "The loaded KNX integration cannot provide the ETS data needed for this trigger.",
  inventory_pending: "Review and approve the panel’s reported KNX inventory on the KNX tab.",
  inventory_missing: "Connect the panel and select this profile in the app so it can report its KNX inventory.",
  no_eligible_object: "No eligible receive object was found. In ETS, configure a function 2 Switch, status object with DPT 1.001, Communication and Write enabled, and exactly one linked group address. Then synchronize the panel and update the ETS project in Home Assistant.",
};
// Android bell formats; aliases cover HA/Python MIME naming differences.
const AUDIO_TYPES = ["audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave", "audio/ogg", "audio/mp4", "audio/mp4a-latm", "audio/x-m4a", "audio/aac", "audio/x-aac", "audio/flac", "audio/x-flac"];
class DahoamBellWorkspace extends HTMLElement {
  constructor() { super(); this.attachShadow({mode:"open"}); this.sequence=0; this.pickerSequence=0; this.dirty=false; }
  configure(hass, profile) { this.hass=hass; this.profile=profile; this.load(); }
  disconnectedCallback() { clearTimeout(this.timer); ++this.sequence; ++this.pickerSequence; }
  refreshTrigger() {
    if (!this.dirty && !this.busy && this.data) {
      this.refreshingTrigger=true;
      this.renderTrigger();
    }
    return this.load();
  }
  async load() {
    const sequence=++this.sequence;
    try {
      const data=await this.hass.callWS({type:"dahoam/bell/get",profile_id:this.profile});
      if (!this.isConnected || sequence!==this.sequence) return;
      this.refreshingTrigger=false;
      // A profile revision can change while the media dialog is open. Rebuild
      // only when the saved settings or actual route choices change.
      const refresh=!this.draft || this.data?.revision!==data.revision || JSON.stringify(this.data?.routes)!==JSON.stringify(data.routes);
      this.data=this.dirty || this.busy ? {...this.data,reported:data.reported,online:data.online,status:data.status,
        trigger_blocker:data.trigger_blocker} : data;
      if (!this.dirty && !this.busy && refresh) { this.draft=structuredClone(data.desired || data.reported || {uid:"",address:-1,enabled:false,volume:.5}); this.render(); }
      else this.renderStatus();
    } catch(error) { if(sequence!==this.sequence)return; this.refreshingTrigger=false; this.error=error.message || String(error); if(!this.shadowRoot.getElementById("status"))this.render();else this.renderStatus(); }
    clearTimeout(this.timer); if(this.isConnected)this.timer=setTimeout(()=>this.load(),5000);
  }
  renderStatus() {
    const node=this.shadowRoot.getElementById("status"); if(!node)return;
    const labels={unmanaged:"Not yet managed in Home Assistant. Existing panel settings remain active until you save.",pending:"Pending — waiting for the panel to save the configuration.",saved:"Configuration saved on panel. Selected audio is stored locally for offline use.",error:"Panel could not apply the configuration. Its previous working settings are retained."};
    const reasons={invalid_audio:"Audio must be supported by Android and contain sound lasting at most two minutes.",route_unavailable:"The configured KNX receive object is not currently available on the panel.",transfer_failed:"Audio transfer or storage failed. The panel will retry while connected."};
    const receiver=this.data ? (this.data.online?"Doorbell receiver online.":"Doorbell receiver offline.") : "";
    node.textContent=this.busy?"Saving doorbell configuration…":this.error || [labels[this.data?.status] || "Loading doorbell settings…",receiver,reasons[this.data?.reported?.error] || "",this.message || ""].filter(Boolean).join(" ");
    this.renderTrigger();
    this.dispatchEvent(new CustomEvent("workspace-state-changed",{bubbles:true,composed:true}));
  }
  renderTrigger() {
    const root=this.shadowRoot, trigger=root.getElementById("route");
    if(!trigger)return;
    const blocker=this.data.trigger_blocker || (!this.data.routes.length && "no_eligible_object");
    const blocked=!!blocker, locked=!!(this.busy||this.refreshingTrigger), draft=this.draft || {};
    const hint=root.getElementById("trigger-help");
    const message=this.refreshingTrigger ? "Checking available triggers…" : blocked ? TRIGGER_HELP[blocker] || TRIGGER_HELP.no_eligible_object : "";
    if(hint.textContent!==message)hint.textContent=message;
    root.getElementById("trigger-setup").hidden=!blocked || this.refreshingTrigger;
    root.getElementById("trigger-disable").hidden=!blocked || this.refreshingTrigger || !draft.uid && !draft.enabled;
    for(const id of ["route","media-picker","upload","file","volume"]) root.getElementById(id).disabled=locked||blocked;
    root.getElementById("enabled").disabled=!!(locked||blocked&&!draft.enabled);
    root.getElementById("save").disabled=!!(locked||blocked&&(draft.enabled||!(this.dirty||draft.uid)));
  }
  changed() { this.dirty=true; this.error=""; this.message=""; this.renderStatus(); }
  discardDraft() {
    this.dirty=false;this.draft=null;this.file=this.media=null;this.error="";this.message="";
    return this.load();
  }
  render() {
    const d=this.draft || {},data=this.data,routes=data?.routes || [];
    const selected=routes.findIndex(r=>r.uid===d.uid&&r.address===d.address);
    if(selected>=0) d.fingerprint=routes[selected].fingerprint;
    this.shadowRoot.innerHTML=`<style>
      :host{display:block;color:var(--primary-text-color,#222)}*{box-sizing:border-box}[hidden]{display:none!important}section{min-width:0}p{line-height:1.5;color:var(--secondary-text-color,#666)}label{display:block;margin:20px 0 8px;font-weight:600}ha-select{display:block;width:100%}ha-switch{margin-inline-end:8px}.actions{display:flex;gap:12px;flex-wrap:wrap;margin:16px 0}.status{line-height:1.5;padding:14px;border-radius:8px;background:var(--primary-background-color,#f4f5f7)}ha-slider{width:min(100%,400px);margin-inline:0;vertical-align:middle}ha-selector{display:block;margin-top:12px}.hint{font-size:14px}#sound{overflow-wrap:anywhere}.check{display:flex;align-items:center;gap:8px}#trigger-help:empty{display:none}
      </style><section><div id="status" class="status" role="status"></div>
      ${data?`<fieldset ${this.busy?"disabled":""} style="border:0;padding:0;margin:0"><ha-select id="route" label="KNX receive object" aria-describedby="trigger-help"></ha-select>
      <p id="trigger-help" class="hint" role="status"></p>
      <ha-button id="trigger-setup" appearance="plain" hidden>Open KNX settings</ha-button>
      <p id="trigger-disable" class="hint" hidden>Turn off the local bell sound and save to clear the unavailable trigger.</p>
      ${d.uid&&selected<0?`<p class="hint">The saved receive object is unavailable. Select a current route before enabling the bell.</p>`:""}
      <p class="hint">This trigger also starts any configured door-intercom call.</p>
      <label>Sound</label><div id="sound">${esc(this.file?.name || this.media?.title || d.asset?.name || d.name || "No sound selected")}${!d.asset&&data.reported?.file&&!this.file&&!this.media?" · existing panel-local file; select or upload a sound to manage it here":""}</div>
      <ha-selector id="media-picker"></ha-selector><div class="actions"><ha-button appearance="plain" id="upload">Upload audio file</ha-button><input id="file" type="file" accept=".mp3,.wav,.ogg,.m4a,.aac,.flac" hidden></div><p class="hint">MP3, WAV, OGG, M4A, AAC or FLAC · up to 16 MB and two minutes.</p>
      <label for="enabled" class="check"><ha-switch aria-label="Enable local bell sound" id="enabled" ${d.enabled?"checked":""}></ha-switch>Enable local bell sound</label><label for="volume">Bell volume <span id="volume-value">${Math.round((d.volume ?? .5)*100)}%</span></label><ha-slider id="volume" aria-label="Bell volume" min="0" max="100" value="${Math.round((d.volume ?? .5)*100)}"></ha-slider>
      <div class="actions"><ha-button appearance="accent" id="save" class="primary">Save to panel</ha-button><ha-button appearance="plain" id="discard">Discard changes</ha-button></div></fieldset>`:""}</section>`;
    if(!data){this.renderStatus();return;}
    this.shadowRoot.querySelectorAll("ha-button,ha-select,ha-switch,ha-slider").forEach(el=>el.disabled=!!this.busy);
    const root=this.shadowRoot;
    const route=root.getElementById("route");
    route.options=[{value:"-1",label:"Unassigned"},...routes.map((r,i)=>({value:String(i),label:`${r.name} · ${ga(r.address)} · ${r.uid}`}))];
    route.value=String(selected);
    route.addEventListener("selected",e=>{route.value=e.detail.value;const r=routes[Number(route.value)];Object.assign(this.draft,r || {uid:"",address:-1,fingerprint:""});this.changed();});
    root.getElementById("enabled").onchange=e=>{this.draft.enabled=e.target.checked;this.changed();};
    root.getElementById("volume").oninput=e=>{this.draft.volume=Number(e.target.value)/100;root.getElementById("volume-value").textContent=`${e.target.value}%`;this.changed();};
    const picker=root.getElementById("media-picker");
    picker.hass=this.hass;
    picker.selector={media:{accept:AUDIO_TYPES,hide_content_type:true}};
    picker.label="Home Assistant bell sound";
    picker.required=false;
    picker.disabled=!!this.busy;
    picker.value=this.media ? {media_content_id:this.media.id,media_content_type:this.media.type,metadata:{title:this.media.title}} : undefined;
    // Restrict only this picker's dialog, using HA's own navigation boundary.
    // Local files can be copied for offline ringing; streams/TTS cannot.
    picker.addEventListener("show-dialog",event=>{
      if(event.detail?.dialogTag!=="dialog-media-player-browse")return;
      const params=event.detail.dialogParams;
      params.navigateIds=[{media_content_id:ROOT,media_content_type:"app"}];
      params.minimumNavigateLevel=1;
    });
    const sequence=++this.pickerSequence,profile=this.profile;
    picker.addEventListener("value-changed",event=>{
      event.stopPropagation();
      if(!this.isConnected||this.busy||profile!==this.profile||sequence!==this.pickerSequence)return;
      const value=event.detail.value;
      if(!value){
        if(this.media){this.media=null;picker.value=undefined;this.changed();root.getElementById("sound").textContent=this.file?.name || this.draft.asset?.name || this.draft.name || "No sound selected";}
        return;
      }
      if(!value.media_content_id?.startsWith(ROOT+"/")||!AUDIO_TYPES.includes(value.media_content_type?.toLowerCase())){
        this.error="Select a supported audio file from Home Assistant's local media folders.";this.renderStatus();return;
      }
      this.media={id:value.media_content_id,title:value.metadata?.title || value.media_content_id,type:value.media_content_type};
      this.file=null;picker.value=value;this.changed();root.getElementById("sound").textContent=this.media.title;
    });
    root.getElementById("upload").onclick=()=>root.getElementById("file").click();
    root.getElementById("file").onchange=e=>{const file=e.target.files[0];if(!file)return;if(file.size===0||file.size>16*1024*1024){this.error="Select a nonempty audio file up to 16 MB.";this.renderStatus();return;}this.file=file;this.media=null;picker.value=undefined;this.changed();root.getElementById("sound").textContent=file.name;};
    root.getElementById("save").onclick=()=>this.save();
    root.getElementById("discard").onclick=()=>this.discardDraft();
    root.getElementById("trigger-setup").onclick=()=>this.dispatchEvent(new CustomEvent("open-knx-setup",{bubbles:true,composed:true}));
    this.renderStatus();
  }
  async save() {
    if(this.busy)return;
    const d=this.draft,route=this.data.routes.find(r=>r.uid===d.uid&&r.address===d.address);
    if(d.enabled&&(!route||(!this.file&&!this.media&&!d.asset))){this.error="Select a compatible KNX receive object and a sound before enabling the bell.";this.renderStatus();return;}
    const settings={uid:route?.uid || "",address:route?.address ?? -1,fingerprint:route?.fingerprint || "",enabled:!!d.enabled,volume:d.volume ?? .5};
    this.busy=true;this.error="";this.render();let fileId;
    try {
      const request={type:"dahoam/bell/save",profile_id:this.profile,revision:this.data.revision,evidence:this.data.evidence,settings};
      if(this.file){const body=new FormData();body.append("file",this.file);const uploaded=await this.hass.fetchWithAuth("/api/file_upload",{method:"POST",body});if(!uploaded.ok)throw new Error("Audio upload failed");fileId=(await uploaded.json()).file_id;request.file_id=fileId;}
      else if(this.media)request.media_id=this.media.id;
      await this.hass.callWS(request);this.dirty=false;this.file=this.media=null;this.message="Configuration saved in Home Assistant.";
    }catch(error){this.error=error.message || String(error);}
    finally{
      if(fileId)try{await this.hass.fetchWithAuth("/api/file_upload",{method:"DELETE",headers:{"Content-Type":"application/json"},body:JSON.stringify({file_id:fileId})});}catch(_){}
      this.busy=false;this.render();await this.load();
    }
  }
}
if(!customElements.get("dahoam-bell-workspace"))customElements.define("dahoam-bell-workspace",DahoamBellWorkspace);
