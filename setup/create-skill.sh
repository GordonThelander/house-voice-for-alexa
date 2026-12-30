#!/usr/bin/env bash
# House Voice for Alexa: creates your private Alexa skill, with no developer console screens.
#
# Run it in Terminal (Mac or Linux) from the folder you downloaded:
#     bash setup/create-skill.sh
#
# It needs Node.js (https://nodejs.org, the LTS version). It runs Amazon's own Alexa Skills Kit
# command-line tool (ask-cli, pinned to version 2.30.7) through npx, so nothing is installed for good.
#
# What it does, in order:
#   1. Opens Amazon's sign-in page in your normal web browser. You sign in yourself.
#   2. Asks for the address shown in the House Voice app on your hub.
#   3. Creates the skill "House Voice" in your Amazon developer account, in development only.
#   4. Loads the skill's words (English: AU, GB, US, CA, IN), sets the address, turns on testing.
#   5. Prints the Skill ID for you to paste into the House Voice app.
#   6. Removes the Amazon sign-in it stored on this computer (unless you pass --keep-sign-in).
#
# Options: --profile NAME  --skill-name NAME  --endpoint ADDRESS  --skip-sign-in  --keep-sign-in
set -euo pipefail

ASK_PROFILE="house-voice"; SKILL_NAME="House Voice"; ENDPOINT=""; SKIP_SIGN_IN=0; KEEP_SIGN_IN=0
while [ $# -gt 0 ]; do
  case "$1" in
    --profile) ASK_PROFILE="$2"; shift 2;;
    --skill-name) SKILL_NAME="$2"; shift 2;;
    --endpoint) ENDPOINT="$2"; shift 2;;
    --skip-sign-in) SKIP_SIGN_IN=1; shift;;
    --keep-sign-in) KEEP_SIGN_IN=1; shift;;
    *) echo "Unknown option $1"; exit 1;;
  esac
done
HERE="$(cd "$(dirname "$0")/.." && pwd)"
ASK_PKG="ask-cli@2.30.7"
# On Windows (Git Bash) Node needs Windows-style paths; on Mac and Linux paths pass through unchanged.
native() { if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else printf '%s' "$1"; fi; }

if ! command -v node >/dev/null 2>&1; then
  echo "Node.js is not installed. Install the LTS version from https://nodejs.org, open a new Terminal and run this again."; exit 1
fi

ask_run() { # runs Amazon's tool with our profile; prints its output; fails loudly
  local out
  if ! out="$(npx --yes -p "$ASK_PKG" ask "$@" --profile "$ASK_PROFILE" 2>&1)"; then
    echo "Amazon's tool failed: ask $1 $2" >&2; echo "$out" >&2; return 1
  fi
  printf '%s' "$out"
}
json_get() { # json_get 'expression on o' : reads JSON (after any leading text) from stdin
  node -e '
    let t=require("fs").readFileSync(0,"utf8"); const i=t.indexOf("{");
    if(i<0){console.error("Expected JSON, got: "+t);process.exit(1)}
    const o=JSON.parse(t.slice(i)); const v=('"$1"'); process.stdout.write(v==null?"":String(v));'
}
wait_status() { # wait_status SKILL_ID RESOURCE EXPRESSION
  local deadline=$(( $(date +%s) + 180 )) status
  while :; do
    sleep 3
    status="$(ask_run smapi get-skill-status --skill-id "$1" --resource "$2" | json_get "$3")"
    [ "$status" = "IN_PROGRESS" ] && [ "$(date +%s)" -lt "$deadline" ] && continue
    break
  done
  [ "$status" = "SUCCEEDED" ] || { echo "Amazon reported '$status' for $2."; exit 1; }
}

TMP="$(mktemp -d)"
cleanup() {
  rm -rf "$TMP"
  if [ "$KEEP_SIGN_IN" -eq 0 ] && [ -f "$HOME/.ask/cli_config" ]; then
    node -e '
      const f=process.argv[1], p=process.argv[2], fs=require("fs");
      const c=JSON.parse(fs.readFileSync(f,"utf8"));
      if(c.profiles && c.profiles[p]){ delete c.profiles[p];
        if(Object.keys(c.profiles).length===0) fs.unlinkSync(f); else fs.writeFileSync(f, JSON.stringify(c,null,2));
        console.log("Removed the Amazon sign-in this script stored on this computer (profile \x27"+p+"\x27)."); }' \
      "$HOME/.ask/cli_config" "$ASK_PROFILE"
  fi
}
trap cleanup EXIT

echo
echo "House Voice for Alexa: skill setup"
echo "-----------------------------------"

if [ "$SKIP_SIGN_IN" -eq 0 ]; then
  echo
  echo "Step 1 of 5. Sign in to Amazon."
  echo "Your web browser will open at Amazon. Sign in with the SAME Amazon account as your Alexa app,"
  echo "and press Allow. Then come back to this window."
  echo "When it asks \"Do you want to link your AWS account\", type n and press Enter."
  echo "(The first run downloads Amazon's tool, which can take a minute.)"
  echo
  npx --yes -p "$ASK_PKG" ask configure --profile "$ASK_PROFILE" || { echo "Sign-in did not finish. Run this again."; exit 1; }
fi

echo
echo "Step 2 of 5. Paste the address from your hub."
echo "On the hub: Apps, House Voice. Copy the long address in the box at the top"
echo "(it starts https://cloud.hubitat.com/api/ and contains access_token=)."
RE='^https://cloud\.hubitat\.com/api/[0-9a-fA-F-]{36}/apps/[0-9]+/alexa\?access_token=[0-9a-fA-F-]{36}$'
while ! [[ "$ENDPOINT" =~ $RE ]]; do
  [ -n "$ENDPOINT" ] && echo "That is not the House Voice address. Copy the whole box and paste it again."
  read -r -p "Address: " ENDPOINT
  ENDPOINT="$(printf '%s' "$ENDPOINT" | tr -d '[:space:]')"
done

echo
echo "Step 3 of 5. Creating the skill in your Amazon developer account..."
node -e '
  const fs=require("fs"); const [src,dst,uri,name]=process.argv.slice(1);
  const m=JSON.parse(fs.readFileSync(src,"utf8")); m.manifest.apis.custom.endpoint.uri=uri;
  for (const l of Object.values(m.manifest.publishingInformation.locales)) l.name=name;
  fs.writeFileSync(dst, JSON.stringify(m,null,2));' "$HERE/skill/skill.json" "$TMP/skill.json" "$ENDPOINT" "$SKILL_NAME"
SID="$(ask_run smapi create-skill-for-vendor --manifest "file:$(native "$TMP")/skill.json" | json_get 'o.skillId')"
[ -n "$SID" ] || { echo "Amazon did not return a Skill ID."; exit 1; }
wait_status "$SID" manifest 'o.manifest.lastUpdateRequest.status'
echo "Skill created."

echo
echo "Step 4 of 5. Loading the skill's words and turning on testing..."
LOCALES="$(json_get 'Object.keys(o.manifest.publishingInformation.locales).join(" ")' < "$HERE/skill/skill.json")"
for L in $LOCALES; do
  ask_run smapi set-interaction-model --skill-id "$SID" --stage development --locale "$L" \
    --interaction-model "file:$(native "$HERE")/skill/interactionModels/model.json" >/dev/null
done
wait_status "$SID" interactionModel \
  '(s=>s.includes("FAILED")?"FAILED":s.includes("IN_PROGRESS")?"IN_PROGRESS":"SUCCEEDED")(Object.values(o.interactionModel).map(x=>x.lastUpdateRequest.status))'
ask_run smapi set-skill-enablement --skill-id "$SID" --stage development >/dev/null
echo "Words loaded for $LOCALES. Testing is on."

echo
echo "Step 5 of 5. Paste this Skill ID into the House Voice app on your hub, then press Done:"
echo
echo "    $SID"
echo
echo "Done. Next: section 3 of the guide (link Hubitat's skill and make one routine per speaker)."
