#!/bin/bash
# Test de l'APK dans l'émulateur Android (CI) : installation, démarrage,
# absence de plantage, frappes aléatoires (monkey), journal et captures.
# Usage : android-smoke-test.sh <apk>   (résultats dans build/emulator/)
set -u
APK=$1
OUT=build/emulator
PKG=org.hydrogenoid.app
fail=0
mkdir -p "$OUT"

adb wait-for-device
adb install -r -g "$APK" || { echo "ÉCHEC : installation de l'APK impossible"; exit 1; }
adb logcat -c
# Réseau coupé : les frappes aléatoires ne doivent pas lancer de téléchargements de kits.
adb shell svc wifi disable || true
adb shell svc data disable || true

echo "== Démarrage"
adb shell am start -W -n "$PKG/.MainActivity" | tee "$OUT/demarrage.txt"
sleep 20
adb exec-out screencap -p > "$OUT/1-apres-demarrage.png"
if [ -z "$(adb shell pidof "$PKG" | tr -d '\r')" ]; then
  echo "ÉCHEC : l'appli ne tourne plus après le démarrage"
  fail=1
fi

echo "== Frappes aléatoires (monkey, 2000 événements)"
adb shell monkey -p "$PKG" --pct-syskeys 0 --pct-appswitch 0 --pct-nav 0 --pct-majornav 0 \
  --throttle 100 -s 42 -v 2000 > "$OUT/monkey.txt" 2>&1
sleep 3
adb exec-out screencap -p > "$OUT/2-apres-monkey.png"

adb logcat -d > "$OUT/logcat-complet.txt"
adb logcat -d -s Hydrogenoid:V h2engine:V AndroidRuntime:E DEBUG:V > "$OUT/logcat-hydrogenoid.txt"

if grep -q "FATAL EXCEPTION" "$OUT/logcat-complet.txt"; then
  echo "ÉCHEC : plantage Java/Kotlin"
  grep -A40 "FATAL EXCEPTION" "$OUT/logcat-complet.txt" | head -80
  fail=1
fi
# Plantage natif (moteur C++) : rapport « tombstone » du système pour notre paquet.
if grep -q ">>> $PKG <<<" "$OUT/logcat-complet.txt"; then
  echo "ÉCHEC : plantage natif"
  grep -B5 -A40 ">>> $PKG <<<" "$OUT/logcat-complet.txt" | head -80
  fail=1
fi
if grep -q -E "// CRASH|Monkey aborted" "$OUT/monkey.txt"; then
  echo "ÉCHEC : plantage pendant les frappes aléatoires"
  grep -A20 "// CRASH" "$OUT/monkey.txt" | head -40
  fail=1
fi
if grep -q "// NOT RESPONDING" "$OUT/monkey.txt"; then
  echo "ATTENTION : l'appli a cessé de répondre (ANR) pendant les frappes aléatoires"
fi
if [ -z "$(adb shell pidof "$PKG" | tr -d '\r')" ]; then
  echo "ATTENTION : l'appli n'est plus en cours d'exécution après les frappes aléatoires"
fi

echo "== Journal de l'appli (extrait)"
grep -E "Démarrage|Moteur natif|Sortie|Kits disponibles|Chanson|Échantillons|ERREUR|ATTENTION|crash" "$OUT/logcat-hydrogenoid.txt" | head -40
echo "== Résultat : $([ $fail = 0 ] && echo OK || echo ÉCHEC)"
exit $fail
