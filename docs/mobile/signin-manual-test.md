# Auto sign-in: manual tests on real routers (Android)

Only the owner runs these on his phone: they send a real password to a real router. Automated tests never do.

**The routers lock the account after a few bad passwords.** Type **one** wrong password per router, open it **once**, and stop.

## Install via adb

From `mobile-app/` in PowerShell (with the phone connected over USB and USB debugging enabled):

```powershell
# Debug build (full sign-in trace in logcat, never passwords):
.\gradlew.bat -Dorg.gradle.jvmargs=-Xmx1536m assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Optional: watch outcomes in a second terminal while testing (passwords are never logged; release builds emit only coarse codes such as `signin.success` / `signin.failed`):

```powershell
adb logcat -c
adb logcat -s RouterPage
```

The debug build logs `signin.step: sign-in <id>: success | failed (...) | uncertain (...) | skipped (...) | declined`.

Make sure the phone is connected to the router's Wi-Fi (with any always-on VPN allowing local network traffic).

---

## Huawei HG531 (`192.168.1.250`)

### A. Right password, once

1. In **Saved routers**, tap **Add router**.
2. Fill in **Name** (e.g. `HG531`), **Address** `192.168.1.250`, leave **Remember sign-in** on, enter **Username** and the correct **Password**, then tap **Save**.
3. Tap **Open** on `HG531`.
4. Expected:
   - The router redirects from `http` to `https` (legacy TLS 1.1).
   - Toast: **"Signing in as …"**.
   - Within a few seconds the router's home page appears and the toast reads **"Signed in as … automatically"** (and the status line under the bar ends with `(success)`).
   - No confirmation dialog is asked over `https`.
5. Tap **Reload** once. Nothing is sent again.
6. Tap **Close** (this wipes cookies, storage and HTTP auth cache).

If the login page stays with empty boxes and no message, **do not retry**: note what you saw and grab `adb logcat -d -s RouterPage`.

### B. Wrong password, ONE time only

The HG531 locks after about three bad passwords. Do this **once only**.

1. Make sure you tapped **Close** after A (so the previous session is wiped).
2. Tap **Edit** on `HG531`, type a wrong password, and tap **Save**.
3. Tap **Open** **once**.
4. Expected:
   - Within a few seconds: toast **"Saved sign-in failed — sign in manually"**, and the status line shows `(failed …)`.
   - The login page stays visible with the router's incorrect-password message.
5. Tap **Reload** once. Nothing is sent.
6. **Do not open it again** with the wrong password. (If you do, Router Page asks **"Sign in to HG531?"** first — tap **Not now**.)
7. Tap **Edit**, enter the correct password, tap **Save**, and tap **Open** once: it signs in automatically as in A.

---

## ZyXEL VMG3625-T50B (`192.168.1.1`)

### A. Right password, once

1. In **Saved routers**, tap **Add router**.
2. Fill in **Name** (e.g. `ZyXEL`), **Address** `192.168.1.1`, leave **Remember sign-in** on, enter **Username** and the correct **Password**, then tap **Save**.
3. Tap **Open** on `ZyXEL`.
4. Expected:
   - The router's app moves itself from `http` to `https` and renders its login view (a few seconds).
   - Toast: **"Signing in as …"**.
   - The router's home page ("Connection Status") appears and the toast reads **"Signed in as … automatically"**.
   - No confirmation dialog is asked over `https`.
5. Tap **Reload** once. Nothing is sent again.
6. Tap **Close**.

### B. Wrong password, ONE time only

1. Make sure you tapped **Close** after A.
2. Tap **Edit** on `ZyXEL` and type a wrong password of **at least 4 characters** (with fewer, the router keeps its Login button disabled and nothing is sent). Tap **Save**.
3. Tap **Open** **once**.
4. Expected:
   - Within a few seconds: toast **"Saved sign-in failed — sign in manually"**.
   - The login page shows the router's incorrect username/password message.
5. Tap **Reload** once. Nothing is sent.
6. **Do not open it again** with the wrong password. (If you do, tap **Not now**.)
7. Tap **Edit**, restore the correct password, tap **Save**, and tap **Open** once: it signs in automatically as in A.

### C. If a router says the account is locked

Wait for the countdown it shows. Do not open the saved router while it counts down.

---

## Other states you may see

| What you see | Meaning | What to do |
| --- | --- | --- |
| **"Sign in to \<name\>?"** with *"The password is sent without encryption."* | Plain-HTTP-only router (asks on every open on Android) | Check the address and tap **Sign in**, or **Not now** |
| **"\<name\>'s certificate changed"** | Upstream TLS cert differs from the saved TOFU pin | Tap **Not now** unless you reset/updated the router; tap **Trust it and sign in** to update the pin |
| **"This router asks for a code — sign in manually"** | CAPTCHA detected; nothing was sent | Sign in by hand |
| **"Auto sign-in isn't supported for this router yet"** | Unrecognised login form; nothing was sent | Sign in by hand |
| **"Signed in elsewhere — sign out there or wait"** | Router reported an active admin session; nothing paused | Sign out elsewhere or wait, then reopen |
| **"Couldn't confirm sign-in — check the page"** | Sent, but success could not be confirmed; next open asks | Check the page and save `adb logcat -d -s RouterPage` |
| **"Type the saved password again (Edit)"** | Keystore vault entry could not be decrypted and was dropped | Tap **Edit** and re-enter the password |

Tapping **Forget** on a saved router deletes its vaulted password and trust binding while keeping the router in the list.
