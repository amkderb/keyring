#!/usr/bin/env bash
set -uo pipefail

OUT=gauntlet
APK=gauntlet-apk/keyring.apk
PKG=com.ace.keyring

adb() { timeout "${ADB_TIMEOUT:-45}" adb "$@"; }

mkdir -p "$OUT"
ADB_TIMEOUT=90 adb wait-for-device
adb shell input keyevent 82 || true
adb shell settings put global hide_error_dialogs 1 || true
adb shell wm size 1080x2340 > "$OUT/wmsize.txt" 2>&1 || true
sleep 2
ADB_TIMEOUT=300 adb install -r "$APK" > "$OUT/install.txt" 2>&1 || { cat "$OUT/install.txt"; exit 1; }
adb shell pm clear "$PKG" > "$OUT/clear.txt" 2>&1 || true
adb shell pm grant "$PKG" android.permission.ACCESS_FINE_LOCATION >/dev/null 2>&1 || true
adb shell settings put secure location_mode 3 >/dev/null 2>&1 || true
# Notifications granted up front for the emulator
adb logcat -c || true
sleep 3

SIZE=$(adb shell wm size | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1)
W=${SIZE%x*}
H=${SIZE#*x}
echo "screen ${W}x${H}" > "$OUT/screen.txt"
: > "$OUT/checks.txt"
: > "$OUT/taps.txt"

check() {
  local name="$1" needle="$2" file="$3"
  if grep -qF -- "$needle" "$file" 2>/dev/null; then
    echo "$name: YES" >> "$OUT/checks.txt"
  else
    echo "$name: NO" >> "$OUT/checks.txt"
  fi
}

check_any() {
  local name="$1" needle="$2"; shift 2
  if grep -qF -- "$needle" "$@" 2>/dev/null; then
    echo "$name: YES" >> "$OUT/checks.txt"
  else
    echo "$name: NO" >> "$OUT/checks.txt"
  fi
}

launch() {
  adb shell am force-stop "$PKG" || true
  sleep 1
  adb shell am start -W -n "$PKG/.MainActivity" "$@" > "$OUT/last_start.txt" 2>&1 || true
}

shot() {
  sleep "$2"
  adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true
  if [ ! -s "$OUT/$1.png" ]; then
    rm -f "$OUT/$1.png"
    # Secure windows block screencap; the emulator's own framebuffer capture still works
    timeout 20 adb emu screenrecord screenshot "$(pwd)/$OUT/$1.png" >/dev/null 2>&1 || true
  fi
  if [ ! -s "$OUT/$1.png" ]; then
    sleep 2
    adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true
  fi
  echo "shot $1"
}

dump_ui() {
  rm -f "$OUT/$1.xml"
  adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1 || true
  for _i in 1 2 3; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1 || true
    if [ -s "$OUT/$1.xml" ]; then return 0; fi
    sleep 2
  done
}

kb_shown() {
  if adb shell dumpsys input_method 2>/dev/null | tr -d '\r' | grep -q 'mInputShown=true'; then echo yes; else echo no; fi
}

kb_off() {
  # The emulator's IME stays up after typing and uiautomator cannot see it; never send BACK
  # here because with no keyboard up BACK would leave the screen. Swipes below stay above it.
  sleep 1
}

scroll_down() {
  adb shell input swipe $((W / 2)) $((H * 45 / 100)) $((W / 2)) $((H * 15 / 100)) 320 || true
  sleep 2
}

scroll_top() {
  for _i in 1 2 3; do
    adb shell input swipe $((W / 2)) $((H * 35 / 100)) $((W / 2)) $((H * 86 / 100)) 250 || true
  done
  sleep 2
}

tap_text() {
  local want="$1"
  local mode="${2:-exact}"
  dump_ui last
  local coords
  coords=$(python3 - "$OUT/last.xml" "$want" "$mode" "$H" "$W" <<'PY'
import sys, re, xml.etree.ElementTree as ET
path, want, mode, H, W = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), int(sys.argv[5])
try:
    root = ET.parse(path).getroot()
except Exception:
    print(''); sys.exit(0)
parent = {c: p for p in root.iter() for c in p}

def own_bounds(n):
    m = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', n.get('bounds') or '')
    if not m:
        return None
    x1, y1, x2, y2 = (int(m.group(i)) for i in (1, 2, 3, 4))
    if x2 > x1 and y2 > y1:
        return (x1, y1, x2, y2)
    return None

def bounds(n):
    cur = n
    for _ in range(6):
        if cur is None:
            return None
        b = own_bounds(cur)
        if b is not None:
            return b
        cur = parent.get(cur)
    return None

best_exact = None
best_any = None
for n in root.iter('node'):
    txt = (n.get('text') or '').strip()
    desc = (n.get('content-desc') or '').strip()
    b = bounds(n)
    if b is None:
        continue
    x1, y1, x2, y2 = b
    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
    if not (10 <= cx < W - 10 and 10 <= cy < H - 10):
        continue
    area = (x2 - x1) * (y2 - y1)
    for cand in (txt, desc):
        if not cand:
            continue
        if cand == want:
            if best_exact is None or area > best_exact[0]:
                best_exact = (area, cx, cy)
        if mode != 'exact' and want.lower() in cand.lower():
            if best_any is None or area > best_any[0]:
                best_any = (area, cx, cy)
best = best_exact if best_exact is not None else (best_any if mode != 'exact' else None)
if best is not None:
    print(f"{best[1]} {best[2]}")
PY
)
  coords=$(echo "$coords" | tr -d '\r' | tail -1)
  if [ -n "$coords" ]; then
    adb shell input tap $coords
    sleep 1
    echo "tapped [$want] at $coords" | tee -a "$OUT/taps.txt"
    return 0
  else
    echo "NOT FOUND: [$want]" | tee -a "$OUT/taps.txt"
    return 1
  fi
}

tap_scroll() {
  local want="$1" tries="${2:-4}"
  for _j in $(seq 1 "$tries"); do
    if tap_text "$want" exact; then return 0; fi
    scroll_down
  done
  return 1
}

ensure_app() {
  # If a system picker (DocumentsUI) or another app is in front, press BACK until Keyring is back on top.
  for _k in 1 2 3; do
    dump_ui last
    if grep -qF "package=\"$PKG\"" "$OUT/last.xml" 2>/dev/null; then return 0; fi
    adb shell input keyevent 4 || true
    sleep 2
  done
  return 0
}

type_pin() {
  local digits="$1"
  dump_ui pinpad
  local coords
  coords=$(python3 - "$OUT/pinpad.xml" "$digits" "$H" "$W" <<'PY'
import sys, re, xml.etree.ElementTree as ET
path, digits, H, W = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
try:
    root = ET.parse(path).getroot()
except Exception:
    print(''); sys.exit(0)
parent = {c: p for p in root.iter() for c in p}
def own_bounds(n):
    m = re.match(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', n.get('bounds') or '')
    if not m: return None
    x1,y1,x2,y2 = (int(m.group(i)) for i in (1,2,3,4))
    return (x1,y1,x2,y2) if x2 > x1 and y2 > y1 else None
def bounds(n):
    cur = n
    for _ in range(6):
        if cur is None: return None
        b = own_bounds(cur)
        if b is not None: return b
        cur = parent.get(cur)
    return None
centers = {}
for n in root.iter('node'):
    txt = (n.get('text') or '').strip()
    if len(txt) == 1 and txt in '0123456789':
        b = bounds(n)
        if b:
            x1,y1,x2,y2 = b
            cx, cy = (x1+x2)//2, (y1+y2)//2
            if 10 <= cx < W-10 and 10 <= cy < H-10:
                centers[txt] = (cx, cy)
out = []
for ch in digits:
    if ch in centers:
        out.append(f"{centers[ch][0]} {centers[ch][1]}")
print(';'.join(out))
PY
)
  if [ -z "$coords" ]; then
    for ((i=0; i<${#digits}; i++)); do tap_text "${digits:$i:1}" exact || true; sleep 0.4; done
  else
    IFS=';' read -ra taps <<< "$coords"
    for t in "${taps[@]}"; do
      if [ -n "$t" ]; then adb shell input tap $t || true; sleep 0.35; fi
    done
  fi
  sleep 1
}

type_in_field() {
  local desc="$1" text="$2" tries="${3:-4}"
  kb_off
  if ! tap_text "$desc" exact; then
    scroll_down
    if ! tap_text "$desc" exact; then
      tap_scroll "$desc" "$tries" || true
    fi
  fi
  sleep 1
  adb shell input text "$text" || true
  sleep 1
  kb_off
  sleep 1
}

# ---------- 1. welcome + vault setup ----------
launch
sleep 5
shot 01-welcome 1
dump_ui 01-welcome
check "welcome title" "KEYRING" "$OUT/01-welcome.xml"
check "welcome tagline" "Your secrets, locked tight" "$OUT/01-welcome.xml"
check "welcome create" "CREATE MY VAULT" "$OUT/01-welcome.xml"
check "welcome bullets" "AES-256-GCM" "$OUT/01-welcome.xml"
tap_text "CREATE MY VAULT" exact || true
sleep 2
dump_ui 02-pin1
check "pin1 title" "CHOOSE A 6-DIGIT PIN" "$OUT/02-pin1.xml"
type_pin "123456"
sleep 2
dump_ui 03-pin2
check "pin2 title" "CONFIRM YOUR PIN" "$OUT/03-pin2.xml"
type_pin "123456"
sleep 3
shot 04-recovery 1
dump_ui 04-recovery
check "recovery title" "YOUR RECOVERY CODE" "$OUT/04-recovery.xml"
check "recovery save button" "I SAVED IT - CONTINUE" "$OUT/04-recovery.xml"
check "recovery note" "Shown once" "$OUT/04-recovery.xml"
tap_text "I SAVED IT - CONTINUE" exact || true
sleep 2
dump_ui 05-after-setup
if grep -qF "NOT NOW" "$OUT/05-after-setup.xml"; then
  tap_text "NOT NOW" exact || true
  sleep 2
fi
sleep 2
shot 06-vault-empty 1
dump_ui 06-vault
check "vault title" "KEYRING" "$OUT/06-vault.xml"
check "vault add button" "+ ADD ITEM" "$OUT/06-vault.xml"
check "vault search" "Search vault" "$OUT/06-vault.xml"
check "vault empty state" "Your vault is empty" "$OUT/06-vault.xml"
check "nav health" "HEALTH" "$OUT/06-vault.xml"
check "nav generator" "GENERATOR" "$OUT/06-vault.xml"
check "nav more" "MORE" "$OUT/06-vault.xml"
check "vault sort a-z" "A-Z" "$OUT/06-vault.xml"
check "vault sort newest" "NEWEST" "$OUT/06-vault.xml"
check "vault 2fa button" "2FA" "$OUT/06-vault.xml"

# ---------- 2. add a login ----------
tap_text "+ ADD ITEM" exact || true
sleep 2
dump_ui 07-addpick
check "addpick title" "ADD TO KEYRING" "$OUT/07-addpick.xml"
check "addpick login" "Login" "$OUT/07-addpick.xml"
check "addpick wifi" "Wi-Fi" "$OUT/07-addpick.xml"
check "addpick card" "Card" "$OUT/07-addpick.xml"
check "addpick note" "Secure note" "$OUT/07-addpick.xml"
tap_text "Login" exact || true
sleep 2
dump_ui 08-edit
check "edit title" "NEW LOGIN" "$OUT/08-edit.xml"
check "edit generate" "GENERATE" "$OUT/08-edit.xml"
check "edit title field" "Title field" "$OUT/08-edit.xml"
check "edit 2fa field" "2FA secret / key" "$OUT/08-edit.xml"
type_in_field "Title field" "GitHub" 3
type_in_field "Username field" "ace" 3
type_in_field "Password field" "123456" 4
sleep 1
dump_ui 09-edit-filled
check "edit weak strength" "Very weak" "$OUT/09-edit-filled.xml"
scroll_down
sleep 1
tap_scroll "SAVE ITEM" 5 || true
sleep 3
shot 10-vault-item 1
dump_ui 10-vault
check "item in vault" "GitHub" "$OUT/10-vault.xml"
check "item username shown" "ace" "$OUT/10-vault.xml"

# ---------- 3. detail, reveal, copy, favourite ----------
tap_text "GitHub" exact || true
sleep 2
shot 11-detail 1
dump_ui 11-detail
check "detail title" "GitHub" "$OUT/11-detail.xml"
check "detail username" "ace" "$OUT/11-detail.xml"
check "detail strength weak" "Very weak" "$OUT/11-detail.xml"
check "detail strength section" "PASSWORD STRENGTH" "$OUT/11-detail.xml"
check "detail show" "SHOW" "$OUT/11-detail.xml"
check "detail copy" "COPY" "$OUT/11-detail.xml"
check "detail history button" "HISTORY (0)" "$OUT/11-detail.xml"
check "detail duplicate button" "DUPLICATE" "$OUT/11-detail.xml"
tap_text "SHOW" exact || true
sleep 1
dump_ui 11b-reveal
check "detail password revealed" "123456" "$OUT/11b-reveal.xml"
tap_text "COPY" exact || true
sleep 1
dump_ui 11c-copied
check "copy banner shown" "copied - clears in 30s" "$OUT/11c-copied.xml"
check "copy clears in 30s" "clears in 30s" "$OUT/11c-copied.xml"
tap_text "☆ FAVOURITE" exact || true
sleep 1
dump_ui 12-fav
check "favourite toggled" "★ FAVOURITE" "$OUT/12-fav.xml"
tap_text "← BACK" exact || true
sleep 2

# ---------- 4. generator + checker ----------
tap_text "GENERATOR" exact || true
sleep 2
shot 13-generator 1
dump_ui 13-generator
check "gen title" "GENERATOR" "$OUT/13-generator.xml"
check "gen new password" "NEW PASSWORD" "$OUT/13-generator.xml"
check "gen length 20" "LENGTH 20" "$OUT/13-generator.xml"
check "gen strong result" "Very strong" "$OUT/13-generator.xml"
check "gen passphrase chip" "PASSPHRASE" "$OUT/13-generator.xml"
check "gen checker title" "CHECK A PASSWORD" "$OUT/13-generator.xml"
tap_text "NEW PASSWORD" exact || true
sleep 1
dump_ui 13b-newpw
check "gen new password strong" "Very strong" "$OUT/13b-newpw.xml"
tap_text "PASSPHRASE" exact || true
sleep 2
dump_ui 13c-passphrase
check "phrase words label" "WORDS 5" "$OUT/13c-passphrase.xml"
check "phrase new button" "NEW PASSPHRASE" "$OUT/13c-passphrase.xml"
scroll_down
sleep 1
tap_scroll "Check password field" 4 || true
sleep 1
kb_off
tap_text "Check password field" exact || true
sleep 1
adb shell input text "123456" || true
sleep 1
kb_off
scroll_down
sleep 1
dump_ui 14-checker
check "checker weak" "Very weak" "$OUT/14-checker.xml"
check "checker crack time" "instantly" "$OUT/14-checker.xml"

# ---------- 5. password health ----------
tap_text "HEALTH" exact || true
sleep 2
shot 15-health 1
dump_ui 15-health
check "health title" "PASSWORD HEALTH" "$OUT/15-health.xml"
check "health score" "/100" "$OUT/15-health.xml"
check "health weak heading" "WEAK PASSWORDS" "$OUT/15-health.xml"
check "health reused heading" "REUSED" "$OUT/15-health.xml"
check "health old heading" "OLD" "$OUT/15-health.xml"
check "health lists item" "GitHub" "$OUT/15-health.xml"

# ---------- 5b. 2FA codes screen (empty, then with a secret at the end) ----------
tap_text "VAULT" exact || true
sleep 2
tap_text "2FA" exact || true
sleep 2
shot 15b-2fa 1
dump_ui 15b-2fa
check "2fa screen title" "2FA CODES" "$OUT/15b-2fa.xml"
check "2fa empty state" "No 2FA keys yet" "$OUT/15b-2fa.xml"
check "2fa add button" "ADD A LOGIN WITH A 2FA KEY" "$OUT/15b-2fa.xml"
tap_text "← BACK" exact || true
sleep 2

# ---------- 6. more: settings, autofill, guide, backup, ask pally ----------
tap_text "MORE" exact || true
sleep 2
shot 16-more 1
dump_ui 16-more
check "more title" "MORE" "$OUT/16-more.xml"
check "more lock now" "LOCK NOW" "$OUT/16-more.xml"
check "more autolock" "AUTO-LOCK AFTER" "$OUT/16-more.xml"
check "more change pin" "CHANGE PIN" "$OUT/16-more.xml"
check "more backup" "ENCRYPTED BACKUP" "$OUT/16-more.xml"
check "more csv" "IMPORT FROM CSV" "$OUT/16-more.xml"
scroll_down
sleep 1
dump_ui 16b-more-b
scroll_down
sleep 1
dump_ui 16c-more-c
scroll_down
sleep 1
dump_ui 16d-more-d
scroll_down
sleep 1
dump_ui 16e-more-e
scroll_down
sleep 1
dump_ui 16f-more-f
scroll_down
sleep 1
dump_ui 16g-more-g
MORE_XMLS="$OUT/16-more.xml $OUT/16b-more-b.xml $OUT/16c-more-c.xml $OUT/16d-more-d.xml $OUT/16e-more-e.xml $OUT/16f-more-f.xml $OUT/16g-more-g.xml"
check_any "more autofill status" "Autofill service:" $MORE_XMLS
check_any "more open autofill" "OPEN AUTOFILL SETTINGS" $MORE_XMLS
check_any "more autofill guide" "AUTOFILL GUIDE" $MORE_XMLS
check_any "more ask pally" "ASK PALLY - REDACTED SHARE" $MORE_XMLS
check_any "more about version" "KEYRING v1.4" $MORE_XMLS
check_any "more block screenshots switch" "Block screenshots" $MORE_XMLS
check_any "more shuffle pin pad switch" "Shuffle PIN pad" $MORE_XMLS
check_any "more autolock 15s" "15 SEC" $MORE_XMLS
check_any "more trash button" "TRASH (0)" $MORE_XMLS

scroll_top
sleep 1
tap_scroll "AUTOFILL GUIDE" 6 || true
sleep 2
dump_ui 17-guide
check "guide title" "AUTOFILL GUIDE" "$OUT/17-guide.xml"
check "guide how works" "HOW IT WORKS" "$OUT/17-guide.xml"
check "guide prompt example" "Fill this login in" "$OUT/17-guide.xml"
check "guide settings button" "OPEN AUTOFILL SETTINGS" "$OUT/17-guide.xml"
tap_text "← BACK" exact || true
sleep 2

scroll_top
sleep 1
tap_scroll "ENCRYPTED BACKUP" 4 || true
sleep 2
dump_ui 18-backup
check "backup title" "ENCRYPTED BACKUP" "$OUT/18-backup.xml"
check "backup export button" "EXPORT BACKUP" "$OUT/18-backup.xml"
tap_text "Export password field" exact || true
sleep 1
adb shell input text "testpass" || true
sleep 1
kb_off
sleep 1
tap_scroll "EXPORT BACKUP" 3 || true
sleep 2
dump_ui 19-backup-done
check "backup saved text" "Saved backup:" "$OUT/19-backup-done.xml"
check "backup share button" "SHARE BACKUP" "$OUT/19-backup-done.xml"
# 1.2 additions on this screen: plain CSV export, Save to Downloads, Bitwarden JSON import
tap_scroll "EXPORT CSV" 4 || true
sleep 2
dump_ui 19b-csv
if grep -qF "CSV written" "$OUT/19b-csv.xml" 2>/dev/null || grep -qF "CSV export written" "$OUT/19b-csv.xml" 2>/dev/null; then echo "csv written banner: YES" >> "$OUT/checks.txt"; else echo "csv written banner: NO" >> "$OUT/checks.txt"; fi
check_any "save to downloads button" "SAVE TO DOWNLOADS" "$OUT/18-backup.xml" "$OUT/19-backup-done.xml" "$OUT/19b-csv.xml"
adb shell ls /sdcard/Android/data/$PKG/files/export 2>/dev/null | tr -d '\r' > "$OUT/backup_ls.txt" || true
if [ ! -s "$OUT/backup_ls.txt" ]; then adb shell run-as $PKG ls files/export 2>/dev/null | tr -d '\r' > "$OUT/backup_ls.txt" || true; fi
if grep -qi "keyring-backup" "$OUT/backup_ls.txt"; then echo "backup file written: YES" >> "$OUT/checks.txt"; else echo "backup file written: NO" >> "$OUT/checks.txt"; fi
if grep -qi "keyring-plain.*\.csv" "$OUT/backup_ls.txt"; then echo "csv file written: YES" >> "$OUT/checks.txt"; else echo "csv file written: NO" >> "$OUT/checks.txt"; fi
CSVF=$(grep -oi 'keyring-plain[^[:space:]]*\.csv' "$OUT/backup_ls.txt" | head -1 | tr -d '\r')
if [ -n "$CSVF" ]; then
  adb shell cat "/sdcard/Android/data/$PKG/files/export/$CSVF" 2>/dev/null | tr -d '\r' > "$OUT/csv-export.txt" || true
  if [ ! -s "$OUT/csv-export.txt" ]; then adb shell run-as $PKG cat "files/export/$CSVF" 2>/dev/null | tr -d '\r' > "$OUT/csv-export.txt" || true; fi
fi
if grep -qF "GitHub" "$OUT/csv-export.txt" 2>/dev/null && grep -qF "ace" "$OUT/csv-export.txt" 2>/dev/null; then echo "csv holds the item: YES" >> "$OUT/checks.txt"; else echo "csv holds the item: NO" >> "$OUT/checks.txt"; fi
# Save to Downloads: the backup card's button is on screen here, and its banner shows the saved file name
tap_text "SAVE TO DOWNLOADS" exact || true
sleep 2
dump_ui 19b2-saved
check "save to downloads banner" "In Downloads/Keyring" "$OUT/19b2-saved.xml"
adb shell ls /sdcard/Download/Keyring 2>/dev/null | tr -d '\r' > "$OUT/downloads_ls.txt" || true
if grep -qi "keyring" "$OUT/downloads_ls.txt"; then echo "file in Downloads/Keyring: YES" >> "$OUT/checks.txt"; else echo "file in Downloads/Keyring: NO" >> "$OUT/checks.txt"; fi
scroll_down
sleep 1
dump_ui 19b3-csv-b
check "csv share button" "SHARE CSV" "$OUT/19b3-csv-b.xml"
# Bitwarden JSON import: put a small Bitwarden export in Downloads, open the picker and pick it
cat > "$OUT/bw-test.json" <<'JSON'
{"encrypted":false,"folders":[],"items":[{"id":"1","type":1,"name":"Bitwarden Imported","notes":"bw note","favorite":false,"login":{"username":"bwuser","password":"bwpass123","uris":[{"uri":"https://bw.example.com"}]}}]}
JSON
adb shell mkdir -p /sdcard/Download >/dev/null 2>&1 || true
adb push "$OUT/bw-test.json" /sdcard/Download/bw-test.json >/dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/bw-test.json >/dev/null 2>&1 || true
sleep 1
for _b in 1 2 3; do
  dump_ui 19c-bitwarden
  if grep -qF "CHOOSE BITWARDEN JSON" "$OUT/19c-bitwarden.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check "bitwarden row" "CHOOSE BITWARDEN JSON" "$OUT/19c-bitwarden.xml"
tap_text "CHOOSE BITWARDEN JSON" exact || true
sleep 2
dump_ui 19d-picker
if grep -qF "com.google.android.documentsui" "$OUT/19d-picker.xml" 2>/dev/null; then echo "bitwarden picker opens: YES" >> "$OUT/checks.txt"; else echo "bitwarden picker opens: NO" >> "$OUT/checks.txt"; fi
tap_text "Show roots" exact || true
sleep 2
dump_ui 19d-roots
tap_text "Downloads" any || true
sleep 2
dump_ui 19d-downloads
tap_scroll "bw-test.json" 3 || true
sleep 3
ensure_app
sleep 1
dump_ui 19e-bw-imported
check "bitwarden imported" "Imported 1 logins from Bitwarden JSON" "$OUT/19e-bw-imported.xml"
for _e in 1 2 3 4 5 6; do
  dump_ui 19e2-share-import
  if grep -qF "IMPORT ENCRYPTED SHARE" "$OUT/19e2-share-import.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check "backup share import button" "IMPORT ENCRYPTED SHARE" "$OUT/19e2-share-import.xml"
check "backup share text field" "Share text field" "$OUT/19e2-share-import.xml"
tap_text "← BACK" exact || true
sleep 2
ensure_app
tap_text "VAULT" exact || true
sleep 2
dump_ui 19f-vault-bw
check "bitwarden item in vault" "Bitwarden Imported" "$OUT/19f-vault-bw.xml"
tap_text "MORE" exact || true
sleep 2

scroll_top
sleep 1
tap_scroll "ASK PALLY - REDACTED SHARE" 7 || true
sleep 2
dump_ui 20-ask
check "ask title" "ASK PALLY" "$OUT/20-ask.xml"
check "ask summary redacted" "no passwords shown" "$OUT/20-ask.xml"
check "ask summary items" "Items: 2" "$OUT/20-ask.xml"
check "ask copy button" "COPY SUMMARY" "$OUT/20-ask.xml"
tap_text "← BACK" exact || true
sleep 2

# ---------- 7. lock, wrong pin, forgot screen, unlock ----------
scroll_top
sleep 1
tap_scroll "LOCK NOW" 5 || true
sleep 2
shot 21-lock 1
dump_ui 21-lock
check "lock enter pin" "ENTER YOUR PIN" "$OUT/21-lock.xml"
check "lock forgot link" "FORGOT PIN? USE RECOVERY CODE" "$OUT/21-lock.xml"
type_pin "111111"
sleep 2
dump_ui 22-wrong
check "wrong pin message" "Wrong PIN" "$OUT/22-wrong.xml"
tap_text "FORGOT PIN? USE RECOVERY CODE" exact || true
sleep 2
dump_ui 23-recover
check "recover title" "RECOVERY CODE" "$OUT/23-recover.xml"
check "recover field" "Recovery code field" "$OUT/23-recover.xml"
check "recover check button" "CHECK CODE" "$OUT/23-recover.xml"
tap_text "← BACK" exact || true
sleep 2
type_pin "123456"
sleep 3
dump_ui 24-unlocked
check "unlocked to vault" "GitHub" "$OUT/24-unlocked.xml"

# ---------- 8. edit item, history, delete confirm ----------
tap_text "GitHub" exact || true
sleep 2
tap_text "EDIT" exact || true
sleep 2
dump_ui 25-edit
check "edit existing title" "EDIT LOGIN" "$OUT/25-edit.xml"
tap_text "Username field" exact || true
sleep 1
adb shell input keyevent 123 || true
adb shell input text "2" || true
sleep 1
kb_off
sleep 1
scroll_down
sleep 1
tap_scroll "SAVE ITEM" 8 || true
sleep 2
dump_ui 26-detail-edited
check "edited username saved" "ace2" "$OUT/26-detail-edited.xml"
check "history count 1" "HISTORY (1)" "$OUT/26-detail-edited.xml"
tap_scroll "HISTORY (1)" 3 || true
sleep 2
dump_ui 27-history
check "history title" "VERSION HISTORY" "$OUT/27-history.xml"
check "history restore button" "RESTORE THIS VERSION" "$OUT/27-history.xml"
tap_text "← BACK" exact || true
sleep 2
scroll_down
sleep 1
tap_scroll "DELETE" 6 || true
sleep 1
dump_ui 28-delete-confirm
check "delete confirm" "MOVE TO TRASH" "$OUT/28-delete-confirm.xml"
tap_text "CANCEL" exact || true
sleep 1

# ---------- 8b. auto-save settings, save prompt, review/undo ----------
tap_text "← BACK" exact || true
sleep 2
tap_text "MORE" exact || true
sleep 2
for i in 1 2 3 4 5 6 7 8; do
  dump_ui "29-auto-$i"
  if grep -qF "REVIEW AUTO-SAVED" "$OUT/29-auto-$i.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check_any "autosave section" "AUTO-SAVE" "$OUT"/29-auto-*.xml
check_any "autosave wifi toggle" "Wi-Fi networks" "$OUT"/29-auto-*.xml
check_any "autosave clipboard toggle" "Clipboard passwords" "$OUT"/29-auto-*.xml
check_any "autosave logins toggle" "Logins from autofill" "$OUT"/29-auto-*.xml
check_any "autosave review button" "REVIEW AUTO-SAVED" "$OUT"/29-auto-*.xml
tap_scroll "Wi-Fi networks" 3 || true
sleep 2
dump_ui 29b-wifi-on
tap_scroll "Clipboard passwords" 3 || true
sleep 1
tap_scroll "TRY CLIPBOARD DETECT (DEMO)" 6 || true
sleep 2
dump_ui 29c-clip-demo
check "clipboard demo banner" "Auto-saved copied text" "$OUT/29c-clip-demo.xml"
tap_scroll "REVIEW AUTO-SAVED" 6 || true
sleep 2
dump_ui 30-autosaved
check "autosaved title" "AUTO-SAVED ITEMS" "$OUT/30-autosaved.xml"
check "autosaved clip item" "Copied password (sample)" "$OUT/30-autosaved.xml"
check "autosaved undo button" "UNDO" "$OUT/30-autosaved.xml"
if grep -qF "AndroidWifi" "$OUT/30-autosaved.xml"; then echo "autosaved wifi item: YES" >> "$OUT/checks.txt"; else echo "autosaved wifi item: NO" >> "$OUT/checks.txt"; fi
if grep -qF "AUTO · Wi-Fi" "$OUT/30-autosaved.xml"; then echo "autosaved auto tag: YES" >> "$OUT/checks.txt"; else echo "autosaved auto tag: NO" >> "$OUT/checks.txt"; fi
if grep -qF "AndroidWifi" "$OUT/30-autosaved.xml"; then
  tap_text "UNDO" exact || true
  sleep 2
  dump_ui 30b-undo
  if grep -qF "AndroidWifi" "$OUT/30b-undo.xml"; then echo "autosaved undo works: NO" >> "$OUT/checks.txt"; else echo "autosaved undo works: YES" >> "$OUT/checks.txt"; fi
fi
tap_text "← BACK" exact || true
sleep 2

# save prompt: NOT NOW saves nothing
tap_scroll "TRY SAVE PROMPT (DEMO)" 6 || true
sleep 2
dump_ui 31-save-prompt
check "save prompt title" "SAVE THIS LOGIN FOR DEMO APP?" "$OUT/31-save-prompt.xml"
check "save prompt username" "ace@example.com" "$OUT/31-save-prompt.xml"
check "save prompt password hidden" "hidden" "$OUT/31-save-prompt.xml"
check "save prompt save" "SAVE" "$OUT/31-save-prompt.xml"
check "save prompt edit" "EDIT" "$OUT/31-save-prompt.xml"
check "save prompt not now" "NOT NOW" "$OUT/31-save-prompt.xml"
tap_text "NOT NOW" exact || true
sleep 2
tap_text "VAULT" exact || true
sleep 2
dump_ui 31b-vault-no-demo
if grep -qF "Demo App" "$OUT/31b-vault-no-demo.xml"; then echo "save prompt not-now saves nothing: NO" >> "$OUT/checks.txt"; else echo "save prompt not-now saves nothing: YES" >> "$OUT/checks.txt"; fi

# save prompt: SAVE saves it
tap_text "MORE" exact || true
sleep 2
tap_scroll "TRY SAVE PROMPT (DEMO)" 7 || true
sleep 2
dump_ui 32-save-prompt-2
tap_text "SAVE" exact || true
sleep 2
dump_ui 32a-saved-banner
check "save banner shown" "Saved Demo App" "$OUT/32a-saved-banner.xml"
tap_text "VAULT" exact || true
sleep 2
dump_ui 32b-vault-demo
check "save prompt saved item" "Demo App" "$OUT/32b-vault-demo.xml"
check "save prompt saved username" "ace@example.com" "$OUT/32b-vault-demo.xml"
check "vault auto tag" "AUTO ·" "$OUT/32b-vault-demo.xml"

# save prompt again: UPDATE offered instead of a duplicate
tap_text "MORE" exact || true
sleep 2
tap_scroll "TRY SAVE PROMPT (DEMO)" 7 || true
sleep 2
dump_ui 33-update-prompt
check "update offered" "ALREADY IN KEYRING" "$OUT/33-update-prompt.xml"
check "update button" "UPDATE" "$OUT/33-update-prompt.xml"
check "save as new button" "SAVE AS NEW" "$OUT/33-update-prompt.xml"
tap_text "UPDATE" exact || true
sleep 2
dump_ui 33a-updated-banner
check "update banner shown" "Updated Demo App" "$OUT/33a-updated-banner.xml"
tap_text "VAULT" exact || true
sleep 2
dump_ui 33b-vault-updated
check "demo still in vault" "Demo App" "$OUT/33b-vault-updated.xml"

# ---------- 8c. 2FA secret -> live code ----------
tap_text "VAULT" exact || true
sleep 2
tap_text "GitHub" exact || true
sleep 2
tap_text "EDIT" exact || true
sleep 2
type_in_field "2FA secret / key" "JBSWY3DPEHPK3PXP" 5
sleep 1
scroll_down
sleep 1
tap_scroll "SAVE ITEM" 8 || true
sleep 2
# 1.3: SHARE ENCRYPTED on the detail screen makes a KEYRING-SHARE-1 text block
scroll_down
sleep 1
tap_scroll "SHARE ENCRYPTED" 6 || true
sleep 1
dump_ui 33c-share-open
check "share encrypted opens" "CREATE ENCRYPTED TEXT" "$OUT/33c-share-open.xml"
tap_text "Share passphrase field" exact || true
sleep 1
adb shell input text "sharepw" || true
sleep 1
kb_off
scroll_down
sleep 1
tap_scroll "CREATE ENCRYPTED TEXT" 5 || true
sleep 2
dump_ui 33d-share-made
check "share text ready" "ENCRYPTED TEXT READY" "$OUT/33d-share-made.xml"
if grep -qF "KEYRING-SHARE-1:" "$OUT/33d-share-made.xml"; then echo "share text prefixed: YES" >> "$OUT/checks.txt"; else echo "share text prefixed: NO" >> "$OUT/checks.txt"; fi
if ! grep -qF "COPY TEXT" "$OUT/33d-share-made.xml"; then
  scroll_down
  sleep 1
  dump_ui 33d2-share-made-b
  SHARE_DUMP="$OUT/33d2-share-made-b.xml"
else
  SHARE_DUMP="$OUT/33d-share-made.xml"
fi
check "share copy button" "COPY TEXT" "$SHARE_DUMP"
check "share text button" "SHARE TEXT" "$SHARE_DUMP"
scroll_top
sleep 1
tap_text "← BACK" exact || true
sleep 2
tap_text "2FA" exact || true
sleep 3
shot 34-2fa-live 1

dump_ui 34-2fa-live
check "2fa live item" "GitHub" "$OUT/34-2fa-live.xml"
check "2fa live timer" "changes every 30s" "$OUT/34-2fa-live.xml"
check "2fa settings label" "6 digits · SHA1 · changes every 30s" "$OUT/34-2fa-live.xml"
check "2fa live copy" "COPY CODE" "$OUT/34-2fa-live.xml"
if grep -qE "[0-9]{3} [0-9]{3}" "$OUT/34-2fa-live.xml"; then echo "2fa live code shown: YES" >> "$OUT/checks.txt"; else echo "2fa live code shown: NO" >> "$OUT/checks.txt"; fi
tap_text "← BACK" exact || true
sleep 2

# ---------- 8c2. 1.3: trash, restore, delete forever ----------
tap_text "VAULT" exact || true
sleep 2
tap_text "Demo App" exact || true
sleep 2
scroll_down
sleep 1
tap_scroll "DELETE" 6 || true
sleep 1
dump_ui 35-trash-confirm
check "delete moves to trash confirm" "MOVE TO TRASH" "$OUT/35-trash-confirm.xml"
tap_text "MOVE TO TRASH" exact || true
sleep 2
dump_ui 35a-after-trash
if grep -qF "Demo App" "$OUT/35a-after-trash.xml"; then echo "trash hides item from vault: NO" >> "$OUT/checks.txt"; else echo "trash hides item from vault: YES" >> "$OUT/checks.txt"; fi
tap_text "MORE" exact || true
sleep 2
scroll_top
sleep 1
dump_ui 35b-more-trash
if grep -qF "TRASH (1)" "$OUT/35b-more-trash.xml"; then echo "trash count 1: YES" >> "$OUT/checks.txt"; else echo "trash count 1: NO" >> "$OUT/checks.txt"; fi
tap_scroll "TRASH (1)" 3 || true
sleep 2
dump_ui 35c-trash-screen
check "trash screen title" "TRASH" "$OUT/35c-trash-screen.xml"
check "trash lists item" "Demo App" "$OUT/35c-trash-screen.xml"
check "trash restore button" "RESTORE" "$OUT/35c-trash-screen.xml"
check "trash delete forever button" "DELETE FOREVER" "$OUT/35c-trash-screen.xml"
check "trash empty button" "EMPTY TRASH" "$OUT/35c-trash-screen.xml"
tap_text "RESTORE" exact || true
sleep 2
dump_ui 35d-restored
check "restore banner" "Restored Demo App" "$OUT/35d-restored.xml"
tap_text "← BACK" exact || true
sleep 2
tap_text "VAULT" exact || true
sleep 2
dump_ui 35e-vault-restored
check "restored item back in vault" "Demo App" "$OUT/35e-vault-restored.xml"
# trash again, then delete forever
tap_text "Demo App" exact || true
sleep 2
scroll_down
sleep 1
tap_scroll "DELETE" 6 || true
sleep 1
tap_text "MOVE TO TRASH" exact || true
sleep 2
tap_text "MORE" exact || true
sleep 2
scroll_top
sleep 1
tap_scroll "TRASH (1)" 3 || true
sleep 2
dump_ui 35f-trash-again
check "trash screen second visit" "DELETE FOREVER" "$OUT/35f-trash-again.xml"
tap_text "DELETE FOREVER" exact || true
sleep 2
dump_ui 35g-emptied
if grep -qF "Demo App" "$OUT/35g-emptied.xml"; then echo "delete forever removes item: NO" >> "$OUT/checks.txt"; else echo "delete forever removes item: YES" >> "$OUT/checks.txt"; fi
if grep -qF "Trash is empty" "$OUT/35g-emptied.xml"; then echo "trash empty state: YES" >> "$OUT/checks.txt"; else echo "trash empty state: NO" >> "$OUT/checks.txt"; fi
tap_text "← BACK" exact || true
sleep 2

# ---------- 8d. 1.2: the vault locks the moment the screen turns off ----------
adb shell input keyevent 26 || true
sleep 2
adb shell input keyevent 26 || true
sleep 2
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
sleep 2
shot 34b-screen-off 1
dump_ui 34b-screen-off
if grep -qF "ENTER YOUR PIN" "$OUT/34b-screen-off.xml" 2>/dev/null; then echo "screen-off lock: YES" >> "$OUT/checks.txt"; else echo "screen-off lock: NO" >> "$OUT/checks.txt"; fi
if grep -qF "ENTER YOUR PIN" "$OUT/34b-screen-off.xml" 2>/dev/null; then
  type_pin "123456"
  sleep 3
  dump_ui 34c-screen-off-unlocked
  check "unlocks again after screen off" "GitHub" "$OUT/34c-screen-off-unlocked.xml"
fi

# ---------- 8e. 1.4: strength sort, custom fields, expiry watch, weak fix, photo attachment, last backup ----------
tap_text "VAULT" exact || true
sleep 2
tap_scroll "STRENGTH" 3 || true
sleep 2
dump_ui 36-strength
check "sort strength chip" "STRENGTH" "$OUT/36-strength.xml"
check "strength sort hint" "Weakest passwords first" "$OUT/36-strength.xml"
check "strength sort keeps item" "GitHub" "$OUT/36-strength.xml"

# 1.4: custom field on GitHub ("Locker" = "2211") and the photo attachment card on the item screen
tap_text "GitHub" exact || true
sleep 2
for _p in 1 2 3 4 5 6; do
  dump_ui 36b-detail-photo-$_p
  if grep -qF "ADD PHOTO" "$OUT/36b-detail-photo-$_p.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check_any "detail photo section" "PHOTO ATTACHMENT" $OUT/36b-detail-photo-*.xml
check_any "detail add photo button" "ADD PHOTO" $OUT/36b-detail-photo-*.xml
scroll_top
sleep 1
tap_text "EDIT" exact || true
sleep 2
for _c in 1 2 3 4 5 6 7 8; do
  dump_ui 36c-edit-custom
  if grep -qF "+ ADD CUSTOM FIELD" "$OUT/36c-edit-custom.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check "custom field add button" "+ ADD CUSTOM FIELD" "$OUT/36c-edit-custom.xml"
tap_text "+ ADD CUSTOM FIELD" exact || true
sleep 2
for _n in 1 2 3; do
  dump_ui 36d-custom-added
  if grep -qF "Custom field name" "$OUT/36d-custom-added.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check "custom field name field" "Custom field name" "$OUT/36d-custom-added.xml"
type_in_field "Custom field name" "Locker" 4
type_in_field "Custom value field" "2211" 4
scroll_down
sleep 1
tap_scroll "SAVE ITEM" 8 || true
sleep 2
for _f in 1 2 3 4 5 6; do
  dump_ui 36e-detail-custom-$_f
  if grep -qF "LOCKER" "$OUT/36e-detail-custom-$_f.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check_any "custom field label in detail" "LOCKER" $OUT/36e-detail-custom-*.xml
check_any "custom field value in detail" "2211" $OUT/36e-detail-custom-*.xml
tap_text "← BACK" exact || true
sleep 2

# 1.4: a card with expiry 01/27 shows up under EXPIRING SOON on the Health tab
tap_text "+ ADD ITEM" exact || true
sleep 2
tap_text "Card" exact || true
sleep 2
dump_ui 36f-new-card
check "new card title" "NEW CARD" "$OUT/36f-new-card.xml"
type_in_field "Title field" "TestCard" 4
type_in_field "Expiry (MM/YY) field" "01/27" 5
scroll_down
sleep 1
tap_scroll "SAVE ITEM" 8 || true
sleep 2
tap_text "HEALTH" exact || true
sleep 3
for _h in 1 2 3 4 5 6; do
  dump_ui 36g-health-expiry
  if grep -qF "EXPIRING SOON" "$OUT/36g-health-expiry.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check "expiry section" "EXPIRING SOON" "$OUT/36g-health-expiry.xml"
check "expiry item listed" "TestCard" "$OUT/36g-health-expiry.xml"
check "expiry date shown" "01/27" "$OUT/36g-health-expiry.xml"
check "expiry days shown" "expires in" "$OUT/36g-health-expiry.xml"

# 1.4: NEW PASSWORD on the weak row swaps in a generated password and copies it
for _w in 1 2 3 4 5 6 7 8; do
  dump_ui 36h-health-weak
  if grep -qF "NEW PASSWORD" "$OUT/36h-health-weak.xml" 2>/dev/null; then break; fi
  scroll_down
  sleep 1
done
check "weak new password button" "NEW PASSWORD" "$OUT/36h-health-weak.xml"
tap_text "NEW PASSWORD" exact || true
sleep 2
dump_ui 36i-health-fixed
check "weak fix copied banner" "generated and copied" "$OUT/36i-health-fixed.xml"

# 1.4: the backup screen shows when the last encrypted backup was made
tap_text "MORE" exact || true
sleep 2
scroll_top
sleep 1
tap_scroll "ENCRYPTED BACKUP" 5 || true
sleep 2
dump_ui 36j-backup-last
check "backup last line" "Last backup:" "$OUT/36j-backup-last.xml"
if grep -qF "Last backup: never" "$OUT/36j-backup-last.xml" 2>/dev/null; then echo "backup last time set: NO" >> "$OUT/checks.txt"; else echo "backup last time set: YES" >> "$OUT/checks.txt"; fi
tap_text "← BACK" exact || true
sleep 1

# ---------- 9. on-device storage and autofill checks ----------
adb shell run-as $PKG ls files 2>/dev/null | tr -d '\r' > "$OUT/vault_ls.txt" || true
if grep -qx "vault.enc" "$OUT/vault_ls.txt"; then echo "vault file written: YES" >> "$OUT/checks.txt"; else echo "vault file written: NO" >> "$OUT/checks.txt"; fi
adb shell run-as $PKG cat files/vault.enc > "$OUT/vault.enc" 2>/dev/null || true
if [ -s "$OUT/vault.enc" ] && ! grep -q "GitHub" "$OUT/vault.enc" 2>/dev/null; then echo "vault encrypted at rest: YES" >> "$OUT/checks.txt"; else echo "vault encrypted at rest: NO" >> "$OUT/checks.txt"; fi
if grep -qF '"bodies"' "$OUT/vault.enc" 2>/dev/null && grep -qF '"idx"' "$OUT/vault.enc" 2>/dev/null; then echo "vault v2 lazy bodies: YES" >> "$OUT/checks.txt"; else echo "vault v2 lazy bodies: NO" >> "$OUT/checks.txt"; fi
adb shell dumpsys package $PKG 2>/dev/null | grep -i "KeyringAutofillService" > "$OUT/autofill_pkg.txt" || true
if [ -s "$OUT/autofill_pkg.txt" ]; then echo "autofill service declared: YES" >> "$OUT/checks.txt"; else echo "autofill service declared: NO" >> "$OUT/checks.txt"; fi
adb shell settings put secure autofill_service "$PKG/.KeyringAutofillService" > "$OUT/autofill_set.txt" 2>&1 || true
sleep 2
adb shell dumpsys autofill 2>/dev/null | grep -i "$PKG" > "$OUT/autofill_bound.txt" || true
if [ -s "$OUT/autofill_bound.txt" ]; then echo "autofill service bound: YES" >> "$OUT/checks.txt"; else echo "autofill service bound: NO" >> "$OUT/checks.txt"; fi

# ---------- logs ----------
adb logcat -d | grep -i "FATAL EXCEPTION" > "$OUT/crash.txt" || true
adb logcat -d > "$OUT/logcat.txt" || true
UT=$(grep -o 'unlock_total_ms=[0-9]*' "$OUT/logcat.txt" 2>/dev/null | tail -1 | cut -d= -f2)
if [ -n "$UT" ] && [ "$UT" -lt 1500 ]; then echo "unlock under 1500ms (${UT}ms): YES" >> "$OUT/checks.txt"; else echo "unlock under 1500ms (${UT}ms): NO" >> "$OUT/checks.txt"; fi
if grep -q 'unlock_ok' "$OUT/logcat.txt" 2>/dev/null; then echo "unlock timing logged: YES" >> "$OUT/checks.txt"; else echo "unlock timing logged: NO" >> "$OUT/checks.txt"; fi
PID=$(adb shell pidof "$PKG" | tr -d '\r' || true)
echo "pid: $PID" > "$OUT/pid.txt"
if [ -n "$PID" ]; then echo "app alive at end: YES" >> "$OUT/checks.txt"; else echo "app alive at end: NO" >> "$OUT/checks.txt"; fi
if [ -s "$OUT/crash.txt" ]; then echo "crash: YES" >> "$OUT/checks.txt"; else echo "crash: NO" >> "$OUT/checks.txt"; fi
echo "--- checks ---"
cat "$OUT/checks.txt" || true
echo "--- taps ---"
cat "$OUT/taps.txt" || true
if [ -s "$OUT/crash.txt" ]; then exit 1; fi
exit 0
