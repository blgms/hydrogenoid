# Hydrogenoid

Boîte à rythmes compatible [Hydrogen](https://github.com/hydrogen-music/hydrogen) pour
**Android** et **PC** (Linux, Windows), avec une interface tactile.

- Kits **.h2drumkit** d'Hydrogen (WAV, FLAC, OGG, AIFF ; couches de vélocité, tour de rôle,
  aléatoire), import de dossiers et d'archives .zip, export .h2drumkit.
- **Séquenceur de patterns** (signatures, résolutions jusqu'au 1/64 et triolets, vélocité,
  panoramique, avance/retard, probabilité, longueur, hauteur par note) et **mode chanson**
  (séquence, patterns empilés, timeline de tempo, boucle).
- Lecture et écriture des **.h2song** (Hydrogen 0.9 à 2.0 en lecture, format 1.2.7 en écriture,
  aller-retour sans perte) et des **.h2pattern** ; import et export **MIDI** standard.
- **Mixeur** : volume, panoramique, mute/solo, vu-mètres, **compresseur et réverb par piste**,
  maître avec limiteur, swing et humanisation.
- Pads 4×4 multitouche, **enregistrement en direct**, entrée **MIDI** (pads de la Swissonic
  DR-101 en USB) et **synchro d'horloge MIDI**.
- **Export WAV** stéréo 16/24/32 bits (et pistes séparées) pour un enregistreur multipiste.

Le moteur audio (C++) reproduit le sampler d'Hydrogen 1.2 (enveloppe ADSR, filtre résonant,
loi de panoramique, sélection des couches, humanisation, swing, lead/lag, groupes
d'étouffement, stop notes) ; il est sans verrou dans le fil audio et précis à l'échantillon.

Guide d'utilisation : [docs/guide-utilisateur.md](docs/guide-utilisateur.md).

## Architecture

| Dossier | Contenu |
|---|---|
| `engine/` | Moteur audio C++17 partagé : sampler, séquenceur, mixeur, effets, export WAV, JNI ; sortie **Oboe** (Android) ou **miniaudio** (PC). Tests : `engine/tests`. |
| `core/` | Kotlin Multiplatform (Android + JVM) : modèle, formats Hydrogen et MIDI, archives, contrôleur d'application (annuler/rétablir, synchro du moteur, imports/exports). |
| `ui/` | Interface Compose Multiplatform commune (pattern, chanson, pads, mixeur, kits). |
| `androidApp/` | Application Android (SAF, MIDI USB, kits fournis). |
| `desktopApp/` | Application PC (Linux/Windows), ligne de commande, paquets portables. |
| `resources/drumkits/` | Kits fournis : GMRockKit et TR808EmulationKit (GPL, repris d'Hydrogen). |

## Construction

Prérequis : JDK 21, SDK Android (plateforme 37.2, build-tools 36.1, NDK 29.0.14206865,
CMake 3.31.6), et pour le PC : gcc/g++, CMake, Ninja (MinGW-w64 pour la DLL Windows).

```sh
./gradlew :androidApp:assembleDebug            # APK de debug
./gradlew :androidApp:assembleRelease          # APK signé (si keystore.properties existe)
./gradlew :desktopApp:run                      # lancer la version PC
./gradlew :desktopApp:packageLinuxPortable     # build/dist/Hydrogenoid-<v>-linux-x64.tar.gz
./gradlew :desktopApp:packageWindowsPortable   # build/dist/Hydrogenoid-<v>-windows-x64.zip
```

Signature release : créer `keystore.properties` à la racine (non versionné) avec `storeFile`,
`storePassword`, `keyAlias`, `keyPassword`.

Ligne de commande (PC) :

```sh
Hydrogenoid --selftest
Hydrogenoid --render chanson.h2song sortie.wav --rate 48000 --bits 24 --tail 3
Hydrogenoid --to-midi chanson.h2song sortie.mid
```

## Tests

```sh
./gradlew :core:jvmTest          # formats Hydrogen (fichiers de test d'Hydrogen 0.9.3 → 2.0), MIDI, archives
./gradlew :desktopApp:test       # Kotlin → JNI → C++ : rendu des démos d'Hydrogen, contrôleur, sortie audio
cmake -S engine -B build/engine -G Ninja -DH2_BUILD_TESTS=ON && cmake --build build/engine \
  && build/engine/h2engine_tests /tmp resources/drumkits/TR808EmulationKit/808_Clap.flac
```

Captures d'écran hors ligne (téléphone et PC) :
`./gradlew :desktopApp:test --tests '*ScreenshotTool*' -Ph2.screenshots=/chemin/dossier`.

## Licence

GPLv2 ou (à votre option) toute version ultérieure — comme Hydrogen. Voir [LICENSE](LICENSE).
Bibliothèques tierces incluses : miniaudio, dr_wav, dr_flac (domaine public / MIT-0),
stb_vorbis (domaine public / MIT), Oboe (Apache 2.0). Kits fournis : GPL (projet Hydrogen).
