# Auto sign-in: manual tests on real routers

Only the owner runs these: they send a real password to a real router. Automated tests never do.

**The routers lock the account after a few bad passwords.** Type **one** wrong password per router, open it **once**, and stop.

## Start

PowerShell, from `browser/`:

```powershell
$env:ROUTERPAGE_LOG = "$env:TEMP\routerpage.log"   # optional; the log holds outcomes, never passwords
npm run start:modern                               # or start:legacy
```

The log line for each attempt is `sign-in <id>: success | failed (...) | skipped (...) | declined`.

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

## A router with no support

Save any router Router Page cannot fill, with Remember sign-in on, and open it. Expected, once per open: "Auto sign-in isn’t supported for this router yet". (The current toast box cuts off the last word.)
