# Auto sign-in: manual tests on real routers

Only the owner runs these: they send a real password to a real router. Automated tests never do.

**The routers lock the account after a few bad passwords.** Type **one** wrong password per router, open it **once**, and stop.

## Start

PowerShell, from `browser/`:

```powershell
$env:ROUTERPAGE_LOG = "$env:TEMP\routerpage.log"   # optional; the log holds outcomes, never passwords
npm run start:modern                               # or start:legacy
```

The log line for each attempt is `sign-in <id>: success | failed (...) | uncertain (...) | skipped (...) | declined`.

## ZyXEL (main router, 192.168.1.1, VMG3625-T50B)

If the router's page is already signed in from earlier in the same run, nothing will happen. Quit Router Page and start it again to get the login page.

### A. Right password, once

1. **Add router**: address `192.168.1.1`, turn on **Remember sign-in**, enter the user name and the correct password, save.
2. Open it.
3. Expected:
   - The loading screen shows "Signing in as …" for a few seconds. The router moves itself from `http` to `https`.
   - The router's home page ("Connection Status") appears and the banner ends with "signed in as … automatically".
   - Normally no question is asked. If "Sign in to …?" appears, press **Sign in**.
4. Press reload once. Nothing is sent again.

If the login page stays with empty boxes and no message, **do not retry**: note what you saw and send the log.

### B. Wrong password, ONE time only

1. Quit Router Page and start it again (this clears the router's session).
2. Edit the router and type a wrong password of **at least 4 characters** (with fewer, the router keeps its Login button disabled and nothing is sent). Save.
3. Open it **once**.
4. Expected:
   - Within a few seconds: the toast "Saved sign-in failed — sign in manually".
   - The login page shows the router's "username or password is not correct" message.
5. Press reload once. Nothing is sent.
6. **Do not open it again** with the wrong password. (If you do, Router Page asks first: press **Not now**.)
7. Edit the router, type the correct password, save. Quit and restart, open it once: it signs in as in A.

### C. If the router says the account is locked

Wait for the time it shows. Do not open the saved router while it counts down.

## Huawei HG531 (192.168.1.250)

The way credentials are handed to the page changed, so repeat the success case once: open the saved HG531 and check that the banner says "signed in as … automatically". No wrong-password run is needed if it was already done.

## Routers reached over plain http

A router that never uses `https` is recognised by its MAC address and by the network:

- The first automatic sign-in asks "Sign in to …?" (also once for routers saved before this change).
- Later opens on the same router are silent.
- If another device answers at that address, Router Page asks again. Press **Not now** unless you know why.

## Generic form (any router without its own model)

Router Page can sign in to a plain login page: one empty password box, usually a user name box, and a button reading Login / Log in / Sign in / OK / دخول. It never fills a page that looks like settings (PPPoE, Wi-Fi, change password, a visible Logout).

The same rule as above applies: **right password once, then a wrong one ONCE only.**

### Which of your routers can use it

- **A router that is not the HG531 or the ZyXEL**: just save it and open it. Nothing else to set.
- To try the generic path on a router that has its own model, set this before starting (development builds only; a packaged build ignores it):

  ```powershell
  $env:ROUTERPAGE_SIGNIN_FORCE_GENERIC = "1"
  npm run start:modern
  ```

- **Your HG531 (192.168.1.250) and ZyXEL (192.168.1.1) are not covered by the generic path**, forced or not. The HG531's Login is a `javascript:` link and the ZyXEL's password box is not a password field. Forced, expect "Auto sign-in isn’t supported for this router yet" on the HG531, and no sign-in on the ZyXEL. Nothing is typed.
- Close that PowerShell window (or `Remove-Item Env:ROUTERPAGE_SIGNIN_FORCE_GENERIC`) afterwards, so the routers use their own models again.

### A. Right password, once

1. **Add router**: its address, **Remember sign-in** on, user name and password. For a password-only router leave **Username (optional)** empty. Save.
2. Open it.
3. Expected: "Router Page found a sign-in form on <address> (<path>). Sign in automatically as <user> from now on?" Check the address, then press **Sign in**.
4. Expected: the router's page appears and the banner ends with "signed in as … automatically". (Without a user name the banner does not say it.)
5. Quit and start again, open it once: it signs in with no question.

| What you see instead | Meaning | What to do |
| --- | --- | --- |
| "This router asks for a code — sign in manually" | CAPTCHA; nothing was sent | Sign in by hand |
| "Auto sign-in isn’t supported for this router yet" | not a form Router Page will fill; nothing was sent | Send a screenshot of the login page |
| "Couldn't confirm sign-in — check the page" | sent, but success could not be told | Look at the page; send the log. The next open asks again |
| "Saved sign-in failed — sign in manually" although the password is right | the page was judged as failed (for example its first page after login shows the word "error" or "failed") | Do not retry; send the log and a screenshot |

### B. Wrong password, ONE time only

1. Quit and start again.
2. Edit the router, type a wrong password, save. Open it **once** and press **Sign in** in the question.
3. Expected: within about 10 seconds "Saved sign-in failed — sign in manually". (If the page shows no error text and does not reload, it can take that long.)
4. Reload once: nothing is sent.
5. **Do not open it again** with the wrong password. (If you do, Router Page asks first: press **Not now**.)
6. Type the correct password again, save, restart, open once: it asks as in A, then signs in.

The log line is `sign-in <id>: login form found (generic-form)`, followed by the outcome.

## A router with no support

Save any router Router Page cannot fill, with Remember sign-in on, and open it. Expected, once per open: "Auto sign-in isn’t supported for this router yet". (The current toast box cuts off the last word.)
