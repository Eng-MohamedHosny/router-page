/**
 * A router model's form login. Everything runs in the router page's MAIN frame through the DevTools
 * protocol: nothing is registered as a new-document script, nothing is left on `window`, and each
 * script re-checks the origin itself, so a navigation between the check and the fill cannot hand the
 * password to another page.
 *
 * Credentials are never part of any script's source: `submitFunction` is a constant and receives them
 * as call arguments (Runtime.callFunctionOn).
 */
/**
 *   ok         the login form is there
 *   wait       this model's page, but the form is not rendered yet (keep polling)
 *   signed-in  this model's page, past the login form (nothing to do, nothing to report)
 *   captcha    a login form that also asks for a code: left to the user
 *   origin     wrong origin or not the main frame
 *   dom        not this model
 */
export type ProbeVerdict = 'ok' | 'wait' | 'signed-in' | 'captcha' | 'origin' | 'dom';

/** 'disabled': the page did not accept the input (its button stayed disabled); nothing was sent */
export type ScriptVerdict = 'ok' | 'origin' | 'dom' | 'disabled';

/** 'busy': the router refused because another session is signed in (one admin at a time); not a wrong password */
export type VerifyState = 'logged-in' | 'failed' | 'busy' | 'login-form' | 'pending';

export interface SignInModel {
  id: string;
  /**
   * The any-router model (generic-form.ts): it runs last, its probe evaluates to a FormProbe and its
   * submit function takes the probed form as a 4th argument; success is judged from observeScript.
   */
  generic?: boolean;
  /** generic only: evaluates to a PageLook, taken before the submit and polled after it */
  observeScript?(origin: string): string;
  /** evaluates to a ProbeVerdict (no credentials) */
  probeScript(origin: string): string;
  /**
   * `function (origin, user, password)`: re-checks origin + DOM, fills the form and submits it ONCE;
   * returns (or resolves to) a ScriptVerdict.
   */
  submitFunction: string;
  /** full-page logins: evaluates to true while the login form is (still) shown after a navigation */
  loginFormShownScript: string;
  /**
   * single-page apps, which sign in without a navigation: evaluates to a VerifyState. 'logged-in'
   * needs the form to be gone AND a positive post-login marker. When set, success is judged by this.
   */
  verifyStateScript?(origin: string): string;
  /** how long success may take (default 10 s) */
  verifyTimeoutMs?: number;
}
