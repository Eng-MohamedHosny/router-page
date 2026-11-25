// Records every push main sends to this view: window.__events[name] = [values], __last[name].
(function () {
  window.__events = {};
  window.__last = {};
  window.__csp = [];
  window.__clicks = 0;
  document.addEventListener('securitypolicyviolation', function (e) {
    window.__csp.push(e.violatedDirective + ' ' + e.blockedURI);
  });
  var out = document.getElementById('out');
  var btn = document.getElementById('btn');
  if (btn) btn.addEventListener('click', function () { window.__clicks++; });

  function record(name, value) {
    (window.__events[name] = window.__events[name] || []).push(value);
    window.__last[name] = value;
    if (out) out.textContent = name;
  }
  Object.keys(window.rp || {}).forEach(function (area) {
    Object.keys(window.rp[area]).forEach(function (method) {
      if (/^on[A-Z]/.test(method)) {
        window.rp[area][method](function (value) { record(area + '.' + method, value); });
      }
    });
  });
})();
