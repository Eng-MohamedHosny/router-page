// Minimal renderer for the Claude Design canvas boards exported in docs/design-handoff/boards (*.dc.html):
// evaluates the board's DCLogic class, expands {{holes}}, <sc-for> and <sc-if>, and renders the result
// statically. Used only to produce reference images of the canvas (test/ui/canvas-ref.mjs).
/* global window, document */
window.renderBoard = function renderBoard(html, setup) {
  const doc = new DOMParser().parseFromString(html, 'text/html');
  const helmet = doc.querySelector('x-dc helmet');
  const styles = helmet ? [...helmet.querySelectorAll('style')].map((s) => s.textContent).join('\n') : '';
  const st = document.createElement('style');
  st.textContent = styles;
  document.head.appendChild(st);
  helmet?.remove();
  const tpl = doc.querySelector('x-dc');
  const code = doc.querySelector('script[data-dc-script]').textContent;
  class DCLogic { constructor() { this.state = {}; this.props = {}; } setState(p) { Object.assign(this.state, p); } }
  const Component = new Function('DCLogic', code + '\nreturn Component;')(DCLogic);
  const comp = new Component();
  if (setup) setup(comp);
  const vals = comp.renderVals();
  const evalIn = (expr, scope) => { try { return new Function('__s', 'with(__s){ return (' + expr + '); }')(scope); } catch (e) { return undefined; } };
  const fill = (str, scope) => str.replace(/\{\{\s*([\s\S]+?)\s*\}\}/g, (_, e) => { const v = evalIn(e, scope); return v == null || typeof v === 'function' ? '' : String(v); });
  function expand(node, scope, out) {
    for (const n of [...node.childNodes]) {
      if (n.nodeType === 3) { out.appendChild(document.createTextNode(fill(n.textContent, scope))); continue; }
      if (n.nodeType !== 1) continue;
      const tag = n.tagName.toLowerCase();
      if (tag === 'sc-for') {
        const m = /\{\{\s*([\s\S]+?)\s*\}\}/.exec(n.getAttribute('list'));
        const list = (m && evalIn(m[1], scope)) || [];
        const as = n.getAttribute('as');
        for (const item of list) expand(n, Object.assign(Object.create(scope), { [as]: item }), out);
        continue;
      }
      if (tag === 'sc-if') {
        const m = /\{\{\s*([\s\S]+?)\s*\}\}/.exec(n.getAttribute('value'));
        if (m && evalIn(m[1], scope)) expand(n, scope, out);
        continue;
      }
      const isSvg = n.namespaceURI === 'http://www.w3.org/2000/svg' || tag === 'svg' || n.closest('svg');
      const el = isSvg ? document.createElementNS('http://www.w3.org/2000/svg', n.tagName) : document.createElement(tag);
      for (const a of [...n.attributes]) {
        if (/^on[A-Z]/.test(a.name) || a.name === 'ref') continue;
        el.setAttribute(a.name, fill(a.value, scope));
      }
      expand(n, scope, el);
      out.appendChild(el);
    }
  }
  const root = document.createElement('div');
  root.id = 'board';
  expand(tpl, Object.assign(Object.create(null), vals), root);
  document.body.appendChild(root);
  return true;
};
