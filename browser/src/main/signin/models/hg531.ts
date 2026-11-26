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

export const hg531: SignInModel = {
  id: 'huawei-hg531',
  probeScript: (origin) => `(function () {
  if (window.top !== window || window.location.origin !== ${JSON.stringify(origin)}) return 'origin';
${FORM}  return 'ok';
})()`,
  submitFunction: `function (origin, user, password) {
  if (window.top !== window || window.location.origin !== origin) return 'origin';
${FORM}  u.value = user;
  p.value = password;
  window.SubmitFormWithChallange(1);
  return 'ok';
}`,
  loginFormShownScript: `!!document.getElementById('txt_Password')`,
};
