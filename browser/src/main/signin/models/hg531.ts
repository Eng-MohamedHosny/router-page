/**
 * Huawei HG531 V1 form login: #txt_Username, #txt_Password and the page's own
 * SubmitFormWithChallange(1), which does the challenge + SHA-256 dance itself.
 */
import type { SignInModel } from './types';

const FORM = `
  var u = document.getElementById('txt_Username');
  var p = document.getElementById('txt_Password');
  if (!u || !p || u.tagName !== 'INPUT' || p.tagName !== 'INPUT' || typeof window.SubmitFormWithChallange !== 'function') return 'dom';
`;

const guard = (origin: string) => `
  if (window.top !== window || window.location.origin !== ${JSON.stringify(origin)}) return 'origin';
`;

export const hg531: SignInModel = {
  id: 'huawei-hg531',
  probeScript: (origin) => `(function () {${guard(origin)}${FORM}  return 'ok';
})()`,
  submitScript: (origin, user, password) => `(function () {${guard(origin)}${FORM}
  u.value = ${JSON.stringify(user)};
  p.value = ${JSON.stringify(password)};
  window.SubmitFormWithChallange(1);
  return 'ok';
})()`,
  loginFormShownScript: `!!document.getElementById('txt_Password')`,
};
