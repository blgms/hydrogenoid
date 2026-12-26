# Cadrage du projet Hydrogenoid

## Vision

Une boîte à rythmes qui reprend les capacités d'Hydrogen (kits, patterns, chansons, formats de
fichiers, moteur de jeu) sur **Android et PC**, avec une interface proche de celle d'Hydrogen
mais adaptée au tactile. Usage visé : composer et jouer des parties de batterie, les piloter
depuis les pads d'une Swissonic DR-101, et sortir une piste stéréo vers un enregistreur
multipiste (export WAV ou sortie audio directe).

## Décisions structurantes (mises à jour le 2026-12-20)

| Sujet | Décision |
|---|---|
| Plates-formes | Android (APK, minSdk 24) et PC Linux/Windows, **une seule base de code** |
| Interface | Compose Multiplatform commune (`ui/`), mise en page adaptée téléphone / PC |
| Logique | Kotlin Multiplatform (`core/`), code partagé Android/JVM avec accès au JDK |
| Moteur | C++17 partagé (`engine/`), sorties Oboe (Android) et miniaudio (PC), pont JNI |
| Formats | Réimplémentation des formats Hydrogen, validée sur les fichiers de test d'Hydrogen |
| Compatibilité | Lecture 0.9.x → 2.0 ; écriture au format 1.2.7 (version stable d'Hydrogen) |
| Extensions | Compresseur/réverb par piste et limiteur stockés dans des balises que Hydrogen ignore |
| Licence | GPLv2+ (comme Hydrogen) ; reprise possible de la logique d'Hydrogen en la citant |
| Langue | Interface et documentation en français ; code et commentaires techniques mixtes |
| Enregistreur | TASCAM DP-008EX : prise analogique par les entrées A/B, ou import de WAV 44,1 kHz / 16 bits (export proposé : 44,1 ou 48 kHz, 16 bits) |
| DR-101 | Contrôleur de l'appli : pads (notes apprises), actions de pilotage ; pas d'horloge documentée |
| Diagnostic | Journal de session (fichier par lancement, plantages, journal natif du moteur), exportable |

## Lots

| Lot | Contenu | État |
|---|---|---|
| 0 | Socle (licence, Gradle, CI) | livré (0.1.0) |
| 1 | Moteur Oboe, kits Hydrogen, pads, mixer | livré (0.2.x), puis remplacé |
| 2 | Socle multiplateforme + nouveau moteur C++ (Android + PC) | livré (0.3.0) |
| 3 | Séquenceur de patterns (grille, signatures, vélocité, règle des propriétés) | livré (0.3.0) |
| 4 | Mode chanson (séquence, patterns empilés, timeline de tempo) | livré (0.3.0) |
| 5 | Formats .h2song / .h2pattern / .h2drumkit (lecture et écriture) | livré (0.3.0) |
| 6 | MIDI : fichiers (import/export), entrée temps réel, horloge | livré (0.3.0) |
| 7 | Mixeur : compresseur et réverb par piste, maître, groove | livré (0.3.0) |
| 8 | Export WAV (stéréo, pistes séparées), ligne de commande | livré (0.3.0) |
| 9 | Paquets PC portables (Linux, Windows) | livré (0.3.0) |
| 10 | Kits en ligne d'hydrogen-music.org (index JSON d'Hydrogen 2.0, repli sur l'ancien flux XML) | livré (0.4.0) |
| 11 | DR-101 contrôleur (connexion auto, apprentissage, actions, moniteur), export DP-008EX, journal de session | livré (0.4.0) |
| 12 | À venir : éditeur d'échantillons, patterns et chansons en ligne (dépôt d'Hydrogen), lecture en arrière-plan Android, automation de vélocité, réglage des composants | à faire |

## Points ouverts

- **Kits en ligne** : faits (lot 10). Le site d'Hydrogen n'a pas de certificat HTTPS valide : la
  liste est lue en HTTP comme le fait Hydrogen, les archives sont contrôlées par leur SHA-256.
- **Lecture écran éteint (Android)** : un service de premier plan serait nécessaire ; pour
  l'instant l'écran reste allumé pendant la lecture.
- **Synchro DR-101** : son manuel ne mentionne que les notes des pads (pas d'horloge ni de
  Start/Stop) ; le moniteur MIDI permet de le vérifier sur l'appareil. À tester : notes réelles
  de « MIDI Out Map Type-1 », alimentation par le téléphone en OTG.

## Références

- Code source d'Hydrogen : https://github.com/hydrogen-music/hydrogen (tag 1.2.7 et master 2.0)
- Oboe : https://github.com/google/oboe — miniaudio : https://miniaud.io
