# Changelog

Tous les changements notables du logiciel sont consignés ici.
Format inspiré de [Keep a Changelog](https://keepachangelog.com/fr/1.1.0/), numérotation
[SemVer](https://semver.org/lang/fr/). Le journal des échanges et des décisions est dans
[HISTORIQUE.md](HISTORIQUE.md).

## [Non publié]

Rien pour l'instant.

## [0.3.0] - 2026-12-20

Refonte complète : une seule base de code pour **Android et PC (Linux, Windows)**.

### Ajouté

- **Version PC** (Linux, Windows) en plus de l'APK Android, avec la même interface.
- **Séquenceur de patterns** : grille tactile, notes colorées selon la vélocité (comme
  Hydrogen), signatures (4/4, 3/4, 7/8…), résolutions 1/4 à 1/64 et triolets, zoom,
  règle d'édition vélocité / panoramique / décalage (lead-lag) / probabilité, propriétés
  par note (longueur, hauteur, note-off), remplissage et effacement de ligne, alignement
  sur la grille, patterns empilés, changement de pattern en fin de boucle.
- **Mode chanson** : séquence de patterns (plusieurs par colonne), boucle, timeline de
  tempo (changements de tempo par colonne), insertion/duplication/suppression de colonnes,
  lecture depuis n'importe quelle colonne.
- **Fichiers .h2song** : lecture des versions 0.9.3 à 2.0 d'Hydrogen, écriture au format
  1.2.7 (aller-retour sans perte) ; **.h2pattern** en lecture et écriture ;
  **.h2drumkit** en export ; sauvegarde automatique et reprise de session.
- **MIDI** : export de fichiers standard (une piste par instrument, canal 10, tempos),
  import de fichiers de batterie (une mesure = un pattern, mesures identiques partagées,
  association des notes par note MIDI puis par nom General MIDI) ; entrée MIDI temps réel
  (pads de la DR-101 en USB), apprentissage de note, filtre de canal ; **synchro d'horloge
  MIDI** (tempo, Start/Stop/Continue, position) avec réglage de décalage.
- **Mixeur** : compresseur (seuil, taux, attaque, relâchement, genou, gain, réduction
  affichée) et **réverb** (taille, amortissement, niveau, son direct, largeur, pré-délai)
  **par piste**, vu-mètres, maître avec **limiteur**, swing et humanisation (temps,
  vélocité), volume du métronome.
- **Pads 4×4** multitouche (disposition de la DR-101), vélocité selon la hauteur de frappe
  ou fixe, **enregistrement en direct** quantifié.
- **Export WAV** stéréo 44,1 / 48 / 96 kHz, 16 / 24 / 32 bits flottants, avec traîne
  réglable, répétitions, métronome facultatif et **pistes séparées** par instrument.
- **Instrument** : enveloppe ADSR, filtre passe-bas résonant, hauteur (fixe et aléatoire),
  gain, groupes d'étouffement, stop note, choix de l'échantillon (vélocité, tour de rôle,
  aléatoire), note MIDI.
- Lecture des échantillons **FLAC, OGG et AIFF** en plus du WAV ; échantillons stéréo.
- Kits **GMRockKit** et **TR808EmulationKit** fournis ; sur PC, les kits d'une installation
  d'Hydrogen sont visibles.
- Chanson de démonstration « Démo Hydrogenoid ».
- PC : ligne de commande (`--render`, `--to-midi`, `--selftest`), raccourcis clavier,
  archives portables Linux et Windows (Java inclus).
- Annuler / rétablir (200 étapes) ; tap tempo.

### Modifié

- Moteur audio entièrement réécrit (C++ partagé Android/PC), fidèle au sampler
  d'Hydrogen 1.2 : enveloppe, filtre, loi de panoramique, couches de vélocité, humanisation,
  swing, lead/lag, probabilité ; précis à l'échantillon, sans verrou dans le fil audio,
  128 voix, rééchantillonnage d'Hermite à la lecture.
- Interface réécrite en Compose, inspirée des couleurs et de la disposition d'Hydrogen,
  adaptée au téléphone (portrait/paysage) et au PC.
- Android : APK signé avec une clé de projet ; cible Android 16 (API 36), minimum Android 7.

### Corrigé

- Les panoramiques des kits au format Hydrogen 1.2 (`<pan>`) sont maintenant lus.
- Plus de mélange en mono des échantillons stéréo.
- Plus de risque de lecture de mémoire libérée lors d'un changement de kit pendant la lecture.
- Plus de craquements dus au verrou dans le fil audio ; polyphonie passée de 24 à 128 voix
  (le vol de voix, qui coupe la note la plus ancienne, devient rare).

## [0.2.3] - 2026-12-20 (base existante `blgms/hydrogenoid`)

### Corrigé

- Crash du mixer : les volumes et panoramiques des kits sont alignés sur la grille des
  sliders ; les valeurs NaN/Infinity sont remplacées.

## [0.2.2] - 2026-12-20

### Ajouté

- Import des archives `.h2drumkit` (tar.gz aux formats pax et GNU), type d'archive
  détecté d'après le contenu du fichier.

## [0.2.1] - 2026-12-20

### Ajouté

- Import de kit depuis une archive `.zip`.

### Corrigé

- Import de dossier avec des URI non standard (Waydroid, gestionnaires de fichiers tiers).

## [0.2.0] - 2026-12-20

### Ajouté

- Moteur audio natif C++/Oboe : sampler polyphonique (24 voix, 32 instruments,
  8 couches de vélocité par instrument), samples WAV PCM 16/24/32 bits et float 32.
- Lecture des kits au format Hydrogen (`drumkit.xml`).
- Pads tactiles : la vélocité dépend de la hauteur du doigt sur le pad.
- Mixer : volume, panoramique et mute par instrument, volume général.
- Kit de démonstration synthétisé, embarqué dans l'application.
- CI GitHub Actions : construction de l'APK de debug et tests unitaires.

## [0.1.0] - 2026-12-20

### Ajouté

- Socle du projet : licence GPLv2+, document de cadrage, structure Gradle Kotlin/Android.
