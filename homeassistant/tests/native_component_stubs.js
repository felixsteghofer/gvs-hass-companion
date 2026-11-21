/* DOM-only controls for the isolated validator fixture. Real HA components, themes,
 * focus and dialogs are exercised by the *_ha_browser and panel_page suites. */
class Control extends HTMLElement {
  constructor(tag) { super(); this.attachShadow({mode:'open',delegatesFocus:true}); this.control=document.createElement(tag); this.shadowRoot.append(this.control); this.control.onchange=event=>{event.stopPropagation();this.dispatchEvent(new Event('change',{bubbles:true,composed:true}));}; }
  get updateComplete() { return Promise.resolve(); }
  get disabled() { return this.control.disabled; }
  set disabled(value) { this.control.disabled=value; }
  get value() { return this.control.value; }
  set value(value) { this.control.value=value ?? ''; }
  focus(options) { this.control.focus(options); }
  connectedCallback() {
    this.control.disabled=this.hasAttribute('disabled');
    this.control.setAttribute('aria-label',this.getAttribute('accessible-label') || this.getAttribute('aria-label') || this.getAttribute('label') || '');
    if(this.hasAttribute('value'))this.value=this.getAttribute('value');
    this.control.style.cssText='font:inherit;min-height:40px;max-width:100%;box-sizing:border-box';
  }
}
customElements.define('ha-button',class extends Control { constructor(){super('button');this.control.append(document.createElement('slot'));} });
customElements.define('ha-input',class extends Control { constructor(){super('input');} connectedCallback(){super.connectedCallback();this.control.type=this.getAttribute('type') || 'text';this.control.placeholder=this.getAttribute('placeholder') || '';} });
customElements.define('ha-select',class extends Control {
  constructor(){super('select');this.control.onchange=()=>this.dispatchEvent(new CustomEvent('selected',{detail:{value:this.value}}));}
  set options(options){this.control.replaceChildren(...options.map(o=>Object.assign(document.createElement('option'),{value:o.value,textContent:o.label})));}
});
for(const [name,type] of [['ha-checkbox','checkbox'],['ha-switch','checkbox'],['ha-slider','range']])customElements.define(name,class extends Control {
  constructor(){super('input');this.control.type=type;}
  connectedCallback(){super.connectedCallback();this.control.checked=this.hasAttribute('checked');for(const key of ['min','max'])if(this.hasAttribute(key))this.control[key]=this.getAttribute(key);}
  get checked(){return this.control.checked;}set checked(value){this.control.checked=value;}
});
