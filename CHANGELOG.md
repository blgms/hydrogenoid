# Changelog

Tous les changements notables du logiciel sont consignés ici.
Format inspiré de [Keep a Changelog](https://keepachangelog.com/fr/1.1.0/), numérotation
[SemVer](https://semver.org/lang/fr/). Le journal des échanges et des décisions est dans
[HISTORIQUE.md](HISTORIQUE.md).

## [Non publié]

Rien pour l'instant : cadrage en cours (voir HISTORIQUE.md, session du 2026-12-20).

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
