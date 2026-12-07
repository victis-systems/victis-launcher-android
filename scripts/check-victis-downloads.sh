#!/usr/bin/env bash
# Checks that every download and page on the Victis apps shelf answers, and that each download is an APK.
# Reads the addresses from the shelf's own list (core/VictisCatalog.kt). Only reads; sends nothing.
#   ./scripts/check-victis-downloads.sh
set -u
CAT=app/src/main/java/systems/victis/launcher/core/VictisCatalog.kt
SITE=https://victis.systems
FAILS=0
urls=$(grep -oE '"(\$SITE|https://)[^"]+"' "$CAT" | tr -d '"' | sed "s#\$SITE#$SITE#")
for u in $urls; do
  case "$u" in
    *.apk)
      head=$(curl -fsL --max-time 60 -r 0-1 "$u" 2>/dev/null | head -c 2)
      if [ "$head" = "PK" ]; then echo "PASS  $u is an APK"; else echo "FAIL  $u is not an APK"; FAILS=$((FAILS + 1)); fi ;;
    */life/|*victis.systems) ;;  # the list page and the bare site address
    *)
      code=$(curl -s -o /dev/null -L --max-time 30 -w '%{http_code}' "$u")
      if [ "$code" = "200" ]; then echo "PASS  $u answers"; else echo "FAIL  $u answered $code"; FAILS=$((FAILS + 1)); fi ;;
  esac
done
echo "$FAILS failed"
[ "$FAILS" -eq 0 ]
