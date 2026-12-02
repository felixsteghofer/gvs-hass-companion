import {confirmAction} from "./ha-ui.js?v=0.1.73";
/** Installed panel app label; the backend supplies versions, older states only digests. */
const installedApp=s=>s.installed_app_version||(s.app_sha256||"").slice(0,12);
const appCurrent=s=>s.app_current??(!!s.app_sha256&&s.app_sha256===s.bundled_app);
/* Admin-only panel provisioning on the panel settings page. */
const PHASES = {
  check: ["connecting", "checked"],
  install: ["connecting", "transferring", "preparing", "handover", "installing", "validating", "installed_test_mode"],
  update: ["connecting", "transferring", "preparing", "handover", "installing", "validating", "activated"],
  activate: ["connecting", "preparing", "handover", "validating", "activated"],
  restore: ["connecting", "preparing", "handover", "restored"],
  recover: ["connecting", "recovering", "recovered"],
  reconcile: ["connecting"],
};
const PHASE_LABELS = {
  connecting: "Connecting to the panel", transferring: "Checking the panel and transferring files",
  preparing: "Saving recovery information", handover: "Handing over hardware", installing: "Installing the app",
  validating: "Validating with commands suppressed", checked: "Panel checked", installed_test_mode: "Installed (test mode)",
  activated: "Panel app selected", restored: "GVS app selected", recovering: "Recovering", recovered: "Rolled back to GVS",
  recovery_failed: "Recovery failed", insufficient_storage: "Not enough storage", interrupted: "Interrupted", check_failed: "Check failed", busy: "Panel busy",
  failed: "Failed", not_started: "Not started",
};
const TITLES = {check: "Checking connection", install: "Installing panel app", update: "Updating panel app", activate: "Switching to panel app",
  restore: "Switching to GVS app", recover: "Recovering the panel", reconcile: "Reconnecting to the installation"};
const STATUS = {checked:"Compatible panel.",connecting:"Connecting…",transferring:"Checking the panel and transferring the installation files…",preparing:"Saving recovery information…",handover:"Handing over hardware…",installing:"Installing panel app…",validating:"Validating with commands suppressed…",installed_test_mode:"Installed in test mode. Choose Use gvs-hass-companion-app to finish setup.",activated:"Panel app selected as Home.",restored:"GVS app selected as Home.",recovered:"Installation rolled back to GVS. Review the panel before retrying.",recovery_failed:"Recovery needs attention. Reconnect and inspect the panel.",interrupted:"Reconnect to read the installation result.",check_failed:"Connection check failed.",busy:"The panel is already being provisioned.",insufficient_storage:"Not enough free storage on the panel. Nothing was changed.",not_started:"No installation started. You can retry."};
const FAILED = new Set(["recovering", "recovered", "recovery_failed", "interrupted", "check_failed", "busy", "failed", "not_started", "insufficient_storage"]);
const esc = (value) => String(value ?? "").replace(/[&<>"']/g, (c) => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const clock = (seconds) => { const s = Math.max(0, Math.round(seconds)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };

class DahoamDeploymentWorkspace extends HTMLElement {
  constructor() { super(); this.attachShadow({mode:"open"}); this.state={}; this.pending=false; this.offset=0; }
  get dirty() { return !!this.addressDirty; }
  discardDraft() { this.addressDirty=false; this.update(); }
  configure(hass, profile) { this.hass=hass; this.profile=profile; this.render(); this.refresh(); }
  connectedCallback() { this.timer=setInterval(()=>this.refresh(),2500); this.ticker=setInterval(()=>this.tick(),1000); }
  disconnectedCallback() { clearInterval(this.timer); clearInterval(this.ticker); }
  async refresh() {
    if(!this.hass || !this.profile || this.fetching)return;
    this.fetching=true;
    try { this.receive(await this.hass.callWS({type:"dahoam/deployment/get",profile_id:this.profile})); }
    catch(error) { this.showError(error); }
    finally { this.fetching=false; }
  }
  receive(state) {
    this.state=state||{};
    // Elapsed time uses the server clock; keep the offset to tick locally between polls.
    if(this.state.now) this.offset=this.state.now-Date.now()/1000;
    this.update();
  }
  showError(error) { this.localError=error.message || "Panel operation failed."; this.shadowRoot.querySelector('[role="alert"]').textContent=this.localError; }
  async run(action) {
    if(this.pending || this.state.running)return;
    // An installed app is updated: same validation and rollback, then back to its previous mode.
    if(action==="install" && (this.state.app_installed || this.state.app_sha256)) action="update";
    const messages={
      update:"Update the panel app? The GVS app takes over briefly. An active panel app becomes active again. Settings, sign-in and test mode are kept. If the update fails, the previous app is restored.",
      install:"Install GVS Hass Companion and its root boot service? The GVS app will temporarily stop. The panel app starts in test mode so you can preview your configuration.",
      activate:"Use GVS Hass Companion as the panel's Home app? Device controls become available unless test mode is enabled.",
      restore:"Give hardware control back to the GVS app and select it as Home? Panel app sign-in and configuration will be retained.",
      recover:"Retry the interrupted transaction's saved recovery procedure and return to GVS?"
    };
    const {host,port}=this.state;
    if(messages[action] && !await confirmAction(this, "Panel app", `${messages[action]} Panel address: ${host}, ADB port ${port}.`))return;
    this.pending=true; this.update();
    this.localError=""; this.shadowRoot.querySelector('[role="alert"]').textContent="";
    try {
      const request={type:"dahoam/deployment/start",profile_id:this.profile,action,confirm:!!messages[action]};
      if(action==="check") { request.host=this.shadowRoot.querySelector("#host").value; request.port=Number(this.shadowRoot.querySelector("#port").value); }
      else if(host) Object.assign(request,{host,port});
      const result=await this.hass.callWS(request);
      if(action==="check") this.addressDirty=false;
      this.receive(result);
    } catch(error) { this.showError(error); }
    finally { this.pending=false; this.update(); }
  }
  render() {
    this.shadowRoot.innerHTML=`<style>
      :host{display:block;--ok:var(--success-color,#218348);--warn:var(--warning-color,#98610b);--bad:var(--error-color,#c63e3e);--accent:var(--primary-color,#03a9f4)}
      p{line-height:1.5;margin:8px 0}label{display:block;margin:12px 0 4px}
      ha-input{display:block;width:100%}
      .actions{display:flex;gap:8px;flex-wrap:wrap;margin:16px 0}

      [role=alert]{color:var(--bad)}[role=alert]:empty{display:none}#status{white-space:pre-wrap;color:var(--secondary-text-color)}small{color:var(--secondary-text-color)}
      .build{display:flex;flex-wrap:wrap;gap:6px 18px;align-items:center;font-size:13px;color:var(--secondary-text-color);margin:4px 0 12px}.build code{font-size:12px;color:var(--primary-text-color)}
      .pill{border-radius:12px;padding:3px 9px;font-size:12px;border:1px solid currentColor}.pill.ok{color:var(--ok)}.pill.warn{color:var(--warn)}.pill.muted{color:var(--secondary-text-color)}
      ol.steps{list-style:none;padding:0;margin:8px 0 4px;display:grid;grid-template-columns:repeat(3,1fr);gap:8px}
      ol.steps li{border:1px solid var(--divider-color);border-radius:10px;padding:10px 12px;min-width:0}
      ol.steps li.done{border-color:var(--ok)}ol.steps li.current{border-color:var(--accent);box-shadow:0 0 0 1px var(--accent) inset}ol.steps li.warn{border-color:var(--warn)}
      .step-head{display:flex;gap:8px;align-items:center;font-weight:500}.mark{width:22px;height:22px;border-radius:50%;display:inline-flex;align-items:center;justify-content:center;font-size:12px;flex-shrink:0;border:1px solid var(--divider-color)}
      li.done .mark{background:var(--ok);border-color:var(--ok);color:#fff}li.current .mark{background:var(--accent);border-color:var(--accent);color:#fff}li.warn .mark{background:var(--warn);border-color:var(--warn);color:#fff}
      .step-note{font-size:12px;color:var(--secondary-text-color);margin-top:4px;overflow-wrap:anywhere}
      .run{border:1px solid var(--divider-color);border-radius:10px;padding:12px 14px;margin:14px 0}.run[hidden]{display:none}
      .run-head{display:flex;justify-content:space-between;gap:12px;align-items:baseline;flex-wrap:wrap}.run-head strong{font-weight:500}.run-time{font-size:12px;color:var(--secondary-text-color);font-variant-numeric:tabular-nums}
      .bar{position:relative;height:8px;border-radius:4px;background:var(--divider-color);overflow:hidden;margin:10px 0 6px}
      .fill{position:absolute;inset:0 auto 0 0;background:var(--accent);border-radius:4px;transition:width .6s ease}.fill.ok{background:var(--ok)}.fill.bad{background:var(--bad)}
      .bar.active .fill::after{content:"";position:absolute;inset:0;background:linear-gradient(90deg,transparent,rgba(255,255,255,.45),transparent);animation:sweep 1.4s linear infinite}
      @keyframes sweep{from{transform:translateX(-100%)}to{transform:translateX(100%)}}@media (prefers-reduced-motion:reduce){.bar.active .fill::after{animation:none}.fill{transition:none}}
      .step-count{font-size:12px;color:var(--secondary-text-color)}
      ul.phases{list-style:none;padding:0;margin:10px 0 0;font-size:13px}ul.phases li{display:flex;gap:8px;align-items:center;padding:3px 0;color:var(--secondary-text-color)}
      ul.phases li.done{color:var(--primary-text-color)}ul.phases li.current{color:var(--primary-text-color);font-weight:500}ul.phases li.bad{color:var(--bad)}
      ul.phases .dot{width:16px;text-align:center;flex-shrink:0}ul.phases .took{margin-left:auto;font-variant-numeric:tabular-nums;font-size:12px;color:var(--secondary-text-color);font-weight:400}
      .spin{display:inline-block;width:10px;height:10px;border:2px solid var(--accent);border-right-color:transparent;border-radius:50%;animation:rot .8s linear infinite}@keyframes rot{to{transform:rotate(360deg)}}
      .hint-next{font-size:13px;margin:8px 0;padding:8px 10px;border-radius:8px;background:var(--secondary-background-color)}.hint-next:empty{display:none}
      h3{font-size:15px;font-weight:500;margin:22px 0 4px;padding-top:14px;border-top:1px solid var(--divider-color)}
      @media (max-width:600px){ol.steps{grid-template-columns:1fr}}
    </style>
    <div class="build" id="build"></div>
    <p class="hint-next" id="next"></p>
    <h3>Panel connection</h3>
    <p>Enable network ADB on the S7, enter its address and check the connection. Accept the authorization prompt on the panel if shown. Supported firmware must allow root ADB.</p>
    <ha-input label="Panel IP address or hostname" accessible-label="Panel IP address or hostname" id="host" autocomplete="off" spellcheck="false"></ha-input>
    <ha-input label="ADB port" accessible-label="ADB port" id="port" type="number" min="1" max="65535" value="5555"></ha-input>
    <div class="actions"><ha-button appearance="plain" data-action="check">Check connection</ha-button><ha-button appearance="plain" data-action="reconcile">Reconnect to installation</ha-button></div>
    <p id="status" role="status" aria-live="polite"></p><p role="alert"></p>
    <ol class="steps" id="steps" aria-label="Installation steps"></ol>
    <div class="actions"><ha-button appearance="plain" data-action="install">Install / update</ha-button><ha-button appearance="plain" data-action="activate">Use gvs-hass-companion-app</ha-button><ha-button appearance="plain" data-action="restore">Use gvs native app</ha-button><ha-button appearance="plain" data-action="recover">Retry recovery</ha-button></div>
    <section class="run" id="run" hidden aria-label="Operation progress">
      <div class="run-head"><strong id="run-title"></strong><span class="run-time" id="run-time"></span></div>
      <div class="bar" id="bar" role="progressbar" aria-valuemin="0" aria-valuemax="100"><div class="fill" id="fill"></div></div>
      <div class="step-count" id="run-step"></div>
      <ul class="phases" id="phases"></ul>
    </section>
    <p>After installation, sign in on the panel, select this profile and preview your configuration in test mode before selecting the panel app as Home.</p>
    <small>You can close this page during installation. Updates keep your settings and sign-in.</small>`;
    this.shadowRoot.querySelectorAll("ha-button[data-action]").forEach(button=>button.addEventListener("click",()=>this.run(button.dataset.action)));
    this.shadowRoot.querySelectorAll("ha-input").forEach(input=>input.addEventListener("input",()=>{
      this.addressDirty=true;
      this.update();
    }));
  }
  /** Overall stage of the panel: check → install → activate. */
  stages() {
    const s=this.state, installed=installedApp(s), current=appCurrent(s);
    const mode=s.mode||({installed_test_mode:"test",activated:"active",restored:"gvs"})[s.status];
    const testMode=mode==="test", activated=mode==="active";
    const check={key:"check",title:"Check connection",state:s.root_adb?"done":"current",
      note:s.root_adb?(s.host?`${s.host}:${s.port}`:"Compatible panel"):"Find the panel over network ADB"};
    const install={key:"install",title:installed&&!current?"Update app":"Install app",
      state:!s.root_adb?"todo":current?"done":"current",
      note:current?"Up to date":installed?"Update available":s.app_installed?"Check for updates":"Not installed"};
    const activate={key:"activate",title:"Use gvs-hass-companion-app",
      state:activated&&current?"done":testMode?"warn":current?"current":"todo",
      note:testMode?"Test mode: commands are suppressed":activated?"Panel app selected":mode==="gvs"?"GVS app selected":"Select the panel app as Home"};
    return [check, install, activate];
  }
  recommended() {
    const s=this.state;
    if(["interrupted","recovery_failed"].includes(s.status))return s.job?"reconcile":"check";
    if(!s.root_adb||this.addressDirty)return "check";
    if(!appCurrent(s))return s.payload_available?"install":"";
    if((s.mode||({installed_test_mode:"test"})[s.status])==="test")return "activate";
    return "";
  }
  update() {
    const s=this.state, busy=this.pending||s.running;
    if(!this.addressDirty) {
      this.shadowRoot.querySelector("#host").value=s.host||"";
      this.shadowRoot.querySelector("#port").value=s.port||5555;
    }
    // Build overview
    const installed=installedApp(s), bundled=s.bundled_app_version||(s.bundled_app||"").slice(0,12);
    const pill=!bundled?'<span class="pill muted">App unavailable</span>':!installed?'<span class="pill muted">Check connection to check for updates</span>'
      :appCurrent(s)?'<span class="pill ok">Up to date</span>':'<span class="pill warn">Update available</span>';
    const label=!bundled?'':!installed?`Bundled ${esc(bundled)}`:appCurrent(s)?esc(installed):`${esc(installed)} → ${esc(bundled)}`;
    this.shadowRoot.querySelector("#build").innerHTML=pill+(label?` <small class="version">${label}</small>`:"");
    this.shadowRoot.querySelector("#steps").innerHTML=this.stages().map((step,i)=>`<li class="${step.state}" aria-current="${step.state==="current"||step.state==="warn"?"step":"false"}"><div class="step-head"><span class="mark" aria-hidden="true">${step.state==="done"?"✓":step.state==="warn"?"!":i+1}</span>${esc(step.title)}</div><div class="step-note">${esc(step.note)}</div></li>`).join("");
    const next=this.recommended();
    const nextText={check:"Next: check the connection to the panel.",install:"Next: install the panel app.",
      activate:"Next: sign in on the panel and preview it in test mode, then choose Use gvs-hass-companion-app.",
      reconcile:"The last operation was interrupted. Reconnect to read the panel's result before anything else."};
    this.shadowRoot.querySelector("#next").textContent=busy?"":(nextText[next]||"");
    this.renderRun();
    this.shadowRoot.querySelector("#status").textContent=[STATUS[s.status]||s.status||"No panel checked yet.",s.firmware||"",s.payload_available===false?"This integration package has no panel payload.":""].filter(Boolean).join("\n");
    this.shadowRoot.querySelector('[role="alert"]').textContent=this.localError||s.error||"";
    this.shadowRoot.querySelectorAll("ha-button[data-action]").forEach(button=>{
      const action=button.dataset.action;
      button.disabled=!!busy || (action==="reconcile"?!s.job:action==="recover"?(!s.job||!["interrupted","recovery_failed"].includes(s.status)):action!=="check"?(!s.root_adb || this.addressDirty || (action==="install"&&!s.payload_available) || ["interrupted","recovery_failed"].includes(s.status)):false);
      button.appearance=action===next?"accent":"plain";
    });
    this.shadowRoot.querySelectorAll("ha-input").forEach(input=>input.disabled=!!busy);
  }
  renderRun() {
    const s=this.state, run=this.shadowRoot.querySelector("#run");
    const phases=Array.isArray(s.phases)?s.phases:[];
    if(!s.action||!phases.length||!s.started){ run.hidden=true; return; }
    run.hidden=false;
    const planned=PHASES[s.action]||["connecting"];
    const seen=phases.map(p=>p[0]);
    const failed=seen.find(p=>FAILED.has(p));
    // Planned order, with any unplanned phases (e.g. recovery) inserted after the phase seen before them.
    const list=[...planned];
    seen.forEach((p,i)=>{ if(!list.includes(p)){ const before=list.indexOf(seen[i-1]); list.splice(before<0?list.length:before+1,0,p); } });
    const current=seen[seen.length-1], lastIndex=list.indexOf(current);
    const finished=!s.running;
    // Phases ahead of the current one are dropped once the run has ended (nothing more will happen).
    const shown=finished?list.filter((p,i)=>i<=lastIndex&&(!failed||seen.includes(p)||i<list.indexOf(failed))):list;
    const total=shown.length;
    const done=finished?total:lastIndex;
    const percent=Math.round(100*Math.min(1,(done+(finished?0:0.5))/total));
    this.shadowRoot.querySelector("#run-title").textContent=(TITLES[s.action]||"Panel operation")+(finished?(failed?" · stopped":" · done"):"");
    const fill=this.shadowRoot.querySelector("#fill"), bar=this.shadowRoot.querySelector("#bar");
    fill.style.width=`${finished?100:percent}%`;
    fill.className="fill"+(finished?(failed?" bad":" ok"):"");
    bar.classList.toggle("active",!finished);
    bar.setAttribute("aria-valuenow",String(finished?100:percent));
    this.shadowRoot.querySelector("#run-step").textContent=finished?(PHASE_LABELS[current]||current)
      :`Step ${Math.min(lastIndex+1,total)} of ${total} · ${PHASE_LABELS[current]||current}`;
    const timeline=new Map(); phases.forEach(([status,at],i)=>{ if(!timeline.has(status)) timeline.set(status,[at,phases[i+1]?.[1]]); });
    this.shadowRoot.querySelector("#phases").innerHTML=shown.map((status,i)=>{
      const reached=timeline.get(status), isCurrent=!finished&&i===lastIndex, bad=FAILED.has(status);
      // A phase before the current one that polling never saw has still been passed.
      const passed=!!reached||i<lastIndex;
      const cls=bad?"bad":isCurrent?"current":passed?"done":"";
      const dot=bad?"✕":isCurrent?'<span class="spin" aria-hidden="true"></span>':passed?"✓":"○";
      const took=reached&&reached[1]?clock(reached[1]-reached[0]):"";
      return `<li class="${cls}"><span class="dot">${dot}</span><span>${esc(PHASE_LABELS[status]||status)}</span><span class="took">${took}</span></li>`;
    }).join("");
    this.tick();
  }
  tick() {
    const s=this.state, label=this.shadowRoot?.querySelector("#run-time");
    if(!label||!s.started||!s.action)return;
    const end=s.running?Date.now()/1000+this.offset:(s.phases?.[s.phases.length-1]?.[1]||s.started);
    const elapsed=end-s.started, usual=s.durations?.[s.action];
    let text=`${s.running?"Elapsed":"Took"} ${clock(elapsed)}`;
    if(s.running&&usual){ const left=usual-elapsed; text+=left>5?` · about ${clock(left)} left`:" · finishing"; }
    label.textContent=text;
  }
}
if(!customElements.get("dahoam-deployment-workspace"))customElements.define("dahoam-deployment-workspace",DahoamDeploymentWorkspace);
