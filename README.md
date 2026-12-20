# Hydrogenoid

Application Android de boîte à rythmes inspirée du logiciel [Hydrogen](https://github.com/hydrogen-music/hydrogen),
avec une interface tactile pensée pour smartphone (pads vélocité-sensibles et grille de séquenceur).

Hydrogenoid est une **réécriture from scratch** : le moteur audio est réimplémenté en Kotlin/C++
(Oboe) et les formats de fichiers d'Hydrogen sont réimplémentés à l'identique, sans réutiliser
le code source d'Hydrogen.

## Fonctionnalités visées

- Support des fichiers **.h2song** et du standard **MIDI**
- Import de kits de batterie depuis la liste du site hydrogen-music.org et depuis des fichiers locaux
- Signatures rythmiques, longueurs de patterns variables et construction de chansons
  à la manière d'Hydrogen
- Interface tactile adaptée à un smartphone Android

## Licence

GPLv2 ou (à votre option) toute version ultérieure — comme Hydrogen lui-même.
Voir [LICENSE](LICENSE).

## Structure du projet

- `app/` — application Android (Kotlin, une activité, moteur audio natif C++/Oboe via JNI)
- `docs/` — documents de cadrage et de conception
- `tools/` — scripts utilitaires (génération du kit de démonstration, etc.)

## Construction

Prérequis : JDK 17, SDK Android (plateforme 34, build-tools 34.0.0, NDK 26.1.10909125).

```bash
./gradlew assembleDebug        # construit l'APK debug
./gradlew testDebugUnitTest    # lance les tests unitaires JVM
```

L'APK est généré dans `app/build/outputs/apk/debug/`.

## Feuille de route

Voir [docs/cadrage.md](docs/cadrage.md) pour le découpage complet en lots.

Lots livrés :

- **Lot 0** — socle du projet (présentation, licence, structure Gradle, CI) ✔
- **Lot 1** — moteur audio Oboe, lecture de kits au format Hydrogen, pads et mixer ✔
- **Lot 2** — séquenceur de patterns (grille, signatures, longueurs variables, tempo, boucle) ✔

Lots à venir :

- Lot 3 — mode chanson
- Lot 4 — format .h2song (lecture/écriture)
- Lot 5 — import de kits en ligne et depuis fichiers locaux
- Lot 6 — MIDI

## Limites connues du lot 2

- **Pattern unique** : pas encore de multi-patterns ni de mode chanson (lot 3).
- **Pas de persistance** : le pattern est perdu au relancement de l'app ou au
  changement de kit.
- Grille en **doubles-croches** : signatures de 1/4 à 12/16, 1 à 4 mesures
  (192 étapes max), une note par instrument et par étape.
- Pas de **swing**.
- Le suivi visuel de la lecture interroge le moteur toutes les 60 ms (indicatif) ;
  le déclenchement audio, lui, est sample-accurate dans le callback natif.
- Modifier la signature ou le nombre de mesures pendant la lecture redémarre
  le pattern depuis le début.

## Limites connues du lot 1

- Samples **WAV uniquement** (PCM 16/24/32 bits et float 32) ; le FLAC utilisé par
  de nombreux kits Hydrogen n'est pas encore supporté.
- Les réglages du mixer ne sont pas persistés entre deux lancements.
- Limites du moteur : 32 instruments, 8 couches de vélocité par instrument, 24 voix.
- ABIs compilées : `arm64-v8a` et `x86_64`.
- Un kit de démonstration synthétisé (`tools/generate_demo_kit.py`) est embarqué ;
  l'import de kits personnels se fait via « Importer un dossier » (dossier contenant
  un `drumkit.xml` et ses samples) ou « Importer un fichier » (archive `.zip`,
  `.h2drumkit` — le tar.gz d'export d'Hydrogen — ou tar simple, détectés d'après le
  contenu du fichier). L'import par fichier est recommandé si le sélecteur de
  fichiers de votre environnement renvoie des URI non standard, par ex. Waydroid.
