/**
 * A router model's form login. The scripts run ONCE in the router page's main frame through the
 * DevTools protocol (Runtime.evaluate). They are never registered as new-document scripts, never
 * leave anything on `window`, and each one re-checks the origin itself, so a navigation between the
 * check and the fill cannot hand the password to another page.
 */
export type ScriptVerdict = 'ok' | 'origin' | 'dom';

export interface SignInModel {
  id: string;
  /** evaluates to a ScriptVerdict: is this model's login form shown at `origin`? (no credentials) */
  probeScript(origin: string): string;
  /** re-checks origin + DOM, fills the form and submits it; evaluates to a ScriptVerdict */
  submitScript(origin: string, user: string, password: string): string;
  /** evaluates to true while the login form is (still) shown */
  loginFormShownScript: string;
}
