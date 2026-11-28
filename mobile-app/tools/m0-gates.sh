#!/usr/bin/env bash
# M0 emulator gates (docs/mobile/m0-findings.md). Needs the mock routers running on this PC
# (./gradlew mockRouter) and the app installed on the emulator.
#
#   tools/m0-gates.sh <serial> <out-dir> <scenario>...
#
# Scenarios drive the DEBUG build through intent extras to its debug screen (the exported alias
# .DebugActivity, which only debug builds have), except "release-*", which types the address into
# the RELEASE build's start page. Only the mocks are ever driven by these scenarios; real routers
# are opened read-only with the "page" scenario: it loads one URL and touches nothing.
set -u
export MSYS_NO_PATHCONV=1

SERIAL=$1
OUT=$2
shift 2
mkdir -p "$OUT"

APP=io.github.engmohamedhosny.routerpage
MOCK=${MOCK_HOST:-10.0.2.2}
HTTP="http://$MOCK:18080"
HTTPS="https://$MOCK:18443"
DES="https://$MOCK:18445"

adbs() { adb -s "$SERIAL" "$@"; }

log_dump() { adbs logcat -d -v time 'RouterPage:V' 'AndroidRuntime:E' '*:S' | tr -d '\r'; }

# wait_for <regex> <seconds>
wait_for() {
  local i=0
  while [ "$i" -lt "$2" ]; do
    log_dump | grep -qE "$1" && return 0
    adbs shell sleep 1
    i=$((i + 1))
  done
  echo "   (timed out after $2 s waiting for: $1)"
  return 1
}

save() {
  local name=$1
  adbs shell sleep 2
  adbs exec-out screencap -p > "$OUT/$name.png"
  log_dump | grep -E 'RouterPage|AndroidRuntime' > "$OUT/$name.log"
  echo "   saved $name.png / $name.log ($(wc -l < "$OUT/$name.log") log lines)"
}

# start <url> [am extras...]
start() {
  local url=$1
  shift
  adbs shell input keyevent KEYCODE_WAKEUP
  adbs shell wm dismiss-keyguard >/dev/null 2>&1
  adbs logcat -c
  adbs shell am start -S -n "$APP/.DebugActivity" --es url "$url" "$@" >/dev/null
}

# Centre of the first UI node whose attribute matches, e.g. node_centre 'class="android.widget.EditText"'
node_centre() {
  adbs shell uiautomator dump /sdcard/rp-ui.xml >/dev/null 2>&1
  adbs shell cat /sdcard/rp-ui.xml | tr '>' '\n' | grep -m1 -F "$1" |
    sed -nE 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p' |
    awk '{ print int(($1 + $3) / 2), int(($2 + $4) / 2) }'
}

# The release build ignores intent extras, so type the address like a user would: on the start
# page of the app, past the tour on a fresh install.
release_start() {
  local url=$1
  adbs shell input keyevent KEYCODE_WAKEUP
  adbs shell wm dismiss-keyguard >/dev/null 2>&1
  adbs logcat -c
  adbs shell am start -S -n "$APP/.AppActivity" >/dev/null
  adbs shell sleep 8
  local field skip
  skip=$(node_centre 'text="Skip"')
  if [ -n "$skip" ]; then
    adbs shell input tap $skip
    adbs shell sleep 2
  fi
  field=$(node_centre 'class="android.widget.EditText"')
  [ -n "$field" ] || { echo "   no text field found"; return 1; }
  adbs shell input tap $field
  adbs shell sleep 1
  adbs shell input text "$url"
  adbs shell sleep 1
  # the keyboard's Go
  adbs shell input keyevent KEYCODE_ENTER
}

for scenario in "$@"; do
  echo "== $scenario"
  case "$scenario" in
    http)           start "$HTTP/" --ez rp.deviceReport true; wait_for 'RPTEST summary' 150; save "$scenario" ;;
    https)          start "$HTTPS/"; wait_for 'RPTEST summary' 150; save "$scenario" ;;
    frames)         start "$HTTPS/frames"; wait_for 'frame-b wss=' 45; wait_for 'frame-a wss=' 15; save "$scenario" ;;
    3des)           start "$DES/plain"; wait_for 'RPTEST summary' 150; save "$scenario" ;;
    wrongrealm-http)  start "$HTTP/plain" --es rp.proxyAuthFault wrongRealm; wait_for 'not the proxy' 30; adbs shell sleep 6; save "$scenario" ;;
    wrongrealm-https) start "$HTTPS/" --es rp.proxyAuthFault wrongRealm; wait_for 'not the proxy' 30; adbs shell sleep 6; save "$scenario" ;;
    wrongpass-http)   start "$HTTP/plain" --es rp.proxyAuthFault wrongPassword; wait_for 'giving up|load error' 30; adbs shell sleep 6; save "$scenario" ;;
    wrongpass-https)  start "$HTTPS/" --es rp.proxyAuthFault wrongPassword; wait_for 'giving up|load error' 30; adbs shell sleep 6; save "$scenario" ;;
    router401-http)   start "$HTTP/basic"; wait_for 'page finished' 40; adbs shell sleep 3; save "$scenario" ;;
    router401-https)  start "$HTTPS/basic"; wait_for 'page finished' 40; adbs shell sleep 3; save "$scenario" ;;
    channel-http)     start "$HTTP/plain" --ez rp.channelProbe true; wait_for 'RPTEST summary' 150; save "$scenario" ;;
    channel-https)    start "$HTTPS/" --ez rp.channelProbe true; wait_for 'RPTEST summary' 150; save "$scenario" ;;
    channel-redirect) start "$HTTP/" --ez rp.channelProbe true --es rp.channelOrigins "$HTTP,$HTTPS"; wait_for 'RPTEST summary' 150; save "$scenario" ;;
    release-https)    release_start "$HTTPS/"; wait_for 'page finished https|page.finished' 60; adbs shell sleep 7; save "$scenario" ;;
    release-3des)     release_start "$DES/plain"; wait_for 'page finished https|page.finished' 60; adbs shell sleep 7; save "$scenario" ;;
    release-http)     release_start "$HTTP/"; wait_for 'page finished https|page.finished' 60; adbs shell sleep 7; save "$scenario" ;;
    page:*)
      # page:<name>:<url>  load one page and record it; nothing is typed or tapped inside it.
      rest=${scenario#page:}
      name=${rest%%:*}
      start "${rest#*:}"
      wait_for 'page finished|load error' 90
      adbs shell sleep 8
      save "$name"
      ;;
    *) echo "unknown scenario $scenario" >&2; exit 2 ;;
  esac
done
