# Manual test on the Windows 7 32-bit box (Pentium, 2 GB RAM)

Goal: find out whether the **Legacy** build (Electron 22.3.27, ia32, Chromium 108) starts, stays stable and stays small enough on the real
old PC, and whether hardware acceleration should be on or off there. The app writes a self-test log for you; you only send it back.

> Everything below is **read-only** against the router: just open the login page, do not log in and do not change settings.

## 1. What to download / copy to the Win7 PC

On a modern PC (this folder builds them: `cd browser && npm ci && npm run install:legacy && npm run dist:legacy`):

| File | Where | Size |
|---|---|---|
| `RouterPage-0.1.0-legacy-ia32.zip` | `browser/release/legacy/` | about 78 MB (the `.7z` next to it is 51 MB, but Win7 can't open `.7z` without 7-Zip) |

Prerequisites, copied on a USB stick **before** you start (a bare Win7 usually has no internet or no working Windows Update). Pick the **x86** package of each:

| # | Need | Link |
|---|---|---|
| 1 | **Windows 7 Service Pack 1**: check *Start > right-click Computer > Properties* says "Service Pack 1" | [KB976932](https://support.microsoft.com/kb/976932) - [Update Catalog](https://www.catalog.update.microsoft.com/Search.aspx?q=KB976932) |
| 2 | **KB2533623** (secure library loading) | [KB2533623](https://support.microsoft.com/help/2533623) - [Update Catalog](https://www.catalog.update.microsoft.com/Search.aspx?q=KB2533623) |
| 3 | **Universal C Runtime, KB2999226** | [KB2999226](https://support.microsoft.com/help/2999226) - [Update Catalog](https://www.catalog.update.microsoft.com/Search.aspx?q=KB2999226) |
| 3b | (alternative / extra) VC++ 2015-2022 Redistributable **x86** | <https://aka.ms/vs/17/release/vc_redist.x86.exe> (the newest builds may refuse Win7; then skip it, #3 is what matters) |
| 4 | Only if an `.msu` says "not applicable" / signature error: **SHA-2 code-signing support, KB4474419** | [KB4474419](https://support.microsoft.com/help/4474419) - [Update Catalog](https://www.catalog.update.microsoft.com/Search.aspx?q=KB4474419) |

Install order: SP1 (reboot) -> KB4474419 if needed (reboot) -> KB2533623 -> KB2999226 (reboot). Double-click each `.msu`.

CPU check: Chromium 108 needs **SSE3**. Any Core 2 / Pentium 4 Prescott or newer has it; a very old Pentium 4 (Northwood) or Athlon XP does not and the exe will not start.
Run `dxdiag` once and note CPU + RAM + graphics for the report.

## 2. Run

1. Unzip `RouterPage-0.1.0-legacy-ia32.zip` to a **writable** folder (Desktop or `C:\RouterPage`). Not `Program Files`: the log is written next to the exe.
2. Plug the PC into the router. Double-click `RouterPage.exe` (default settings).
3. In the address bar type the router address (for the HG531: `192.168.1.250`) and press Enter. The login page should appear. Leave it open for **20 seconds**, then close the window normally.
4. Open `RouterPage-selftest.log` (Notepad). Copy it as `selftest-default.log` (the next launch renames the old one to `.prev`, so copy before relaunching).

What a good log shows: `channel: legacy`, `low-resource: ON (auto: legacy channel)`, `hardware-acceleration: off (auto...)`, `sandbox: ... process.sandboxed=true`,
`processes: ui renderer pid=A, router renderer pid=B -> separated`, a `router-handshake: ... rung 1 TLSv1.1 AES256-SHA in N ms` line and a `memory:` line (about +10 s after start).
Target on the HG531 login page: **total working set < 200 MB** (see the `memory:` line; on the dev PC we measured about 300 MB, the old PC may differ: that is what this test tells us).

If the app **does not start**, run it from a command prompt to get Chromium's own log and send that instead:

```
cd C:\RouterPage
RouterPage.exe --enable-logging --log-file=C:\RouterPage\chromium.log
```

A missing-DLL popup (`api-ms-win-crt-...dll`, `VCRUNTIME140.dll`) means prerequisite #3 is missing.

## 3. A/B: hardware acceleration on vs off (the one real question)

Low-resource mode turns hardware acceleration **off** by default (software rendering saves RAM but can be slower or flicker on very old GPUs).
Test both, same router page, same 20 seconds, copy the log after each:

| Run | How to start | Save the log as |
|---|---|---|
| A | double-click `RouterPage-GPU-OFF.bat` | `selftest-gpu-off.log` |
| B | double-click `RouterPage-GPU-ON.bat` | `selftest-gpu-on.log` |

(The batch files just run `RouterPage.exe --hwaccel=off` / `--hwaccel=on`. The log line `hardware-acceleration:` says which one really ran: "forced off/on (command line)".)

While each run is open note, in a few words: did the window open straight away or was it black / white / flickering for a while? Is scrolling and typing in the address bar smooth?
Optional extra: Task Manager > Processes > "Show processes from all users": the `RouterPage.exe` rows (there should be about 5) and their memory total.

If the page looks broken with GPU on (black window, garbage), that decides it: keep it off. If both are fine, the log with the lower `memory:` line and the faster `startup:` line wins.

## 4. Optional: normal mode

To see what low-resource mode buys: `RouterPage.exe --no-low-resource` -> save the log as `selftest-normal.log`. Same for `--low-resource=on` on a 64-bit machine.

## 5. What to send back

* `selftest-default.log`, `selftest-gpu-off.log`, `selftest-gpu-on.log` (and `selftest-normal.log`, `chromium.log` if you made them)
* The `dxdiag` text (`dxdiag /t dxdiag.txt`) or just: Windows edition + service pack, CPU model, RAM, graphics adapter
* One screenshot of the login page, and a short note on A vs B (smooth / slow / black window / crash)
* Anything odd: a crash dialog, a missing-DLL message, how long the first window took to appear

The logs contain only versions and measurements (no cookies, passwords or full addresses; private IPs are shown as `192.168.1.x`), so it is safe to send them as they are.

---

## ملخص بالعربي

1. انسخ `RouterPage-0.1.0-legacy-ia32.zip` + ملفات التحديثات (SP1 ثم KB2533623 ثم KB2999226، نسخة **x86**) على فلاشة.
2. ثبّت التحديثات بالترتيب وأعد التشغيل، وفك الضغط عن البرنامج في مجلد يمكن الكتابة فيه (مثلاً `C:\RouterPage`).
3. شغّل `RouterPage.exe`، اكتب عنوان الراوتر (مثلاً `192.168.1.250`) واتركه 20 ثانية ثم أغلقه. انسخ `RouterPage-selftest.log` باسم `selftest-default.log`. **لا تسجّل دخول ولا تغيّر أي إعداد.**
4. جرّب `RouterPage-GPU-OFF.bat` ثم `RouterPage-GPU-ON.bat` (نفس الخطوات) واحفظ كل log باسم مختلف.
5. ابعت الملفات الثلاثة + معلومات الجهاز (`dxdiag /t dxdiag.txt`) + لقطة شاشة + ملاحظتك: أيهما أسرع وأنعم، وهل ظهرت شاشة سوداء أو توقف.
