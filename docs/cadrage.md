# Cadrage du projet Hydrogenoid

## Vision

Porter l'expérience d'Hydrogen (boîte à rythmes open source pour Linux) sur Android,
avec une interface repensée pour le tactile : pads vélocité-sensibles, grille de
séquenceur, gestion des chansons. L'objectif n'est pas de transposer l'interface Qt
d'Hydrogen, mais de retrouver ses capacités musicales sur smartphone.

## Décisions structurantes

| Sujet | Décision |
|---|---|
| Moteur | Réécriture from scratch : Kotlin pour l'application et la logique, C++ (Oboe) pour le moteur audio temps réel, pont JNI |
| Formats | Réimplémentation des formats Hydrogen (.h2song, drumkit.xml) en Kotlin, validée contre des fichiers produits par Hydrogen desktop |
| Licence | GPLv2+ (comme Hydrogen) |
| Interface | Paradigme pads + grille, pensé tactile dès le départ |
| Langue de l'application | Français (publique visé francophone), code et commentaires en anglais |

## Périmètre fonctionnel (issu de la demande initiale)

1. Support des fichiers **.h2song** et du standard **MIDI**
2. Import de kits de batterie depuis la liste du site hydrogen-music.org
   (`feeds/drumkits_list.php`) et depuis des fichiers téléchargés localement
3. Signatures rythmiques, longueurs de patterns, construction de chansons
   comme dans Hydrogen
4. Interface adaptée à un smartphone Android

## Découpage en lots

Chaque lot est livré sur une branche dédiée avec une pull request vers `main`.

- **Lot 0 — Socle** : présent document, licence GPLv2+, structure Gradle Kotlin/Android,
  CI GitHub Actions (build + tests unitaires).
- **Lot 1 — Moteur audio & kits locaux** : moteur sampler Oboe (voix polyphoniques,
  couches de vélocité), lecture d'un drumkit au format Hydrogen (`drumkit.xml` + samples
  WAV), mixer volume/panoramique par instrument, pads tactiles vélocité-sensibles,
  kit de démonstration embarqué.
- **Lot 2 — Séquenceur de patterns** : grille pas-à-pas, signatures rythmiques,
  longueurs de pattern variables, vélocité par pas, tempo, lecture en boucle.
- **Lot 3 — Mode chanson** : chaîne de patterns, timeline, enchaînement à la Hydrogen.
- **Lot 4 — Format .h2song** : parsing XML en lecture puis écriture, validation contre
  des fichiers produits par Hydrogen desktop.
- **Lot 5 — Import de kits en ligne** : navigation dans la liste de kits du site,
  téléchargement et installation, import de fichiers locaux.
- **Lot 6 — MIDI** : import/export de fichiers MIDI standard (patterns et chansons).

## Points ouverts

- **Flux de kits en ligne** : l'ancien `feeds/drumkits_list.php` semble remplacé dans
  le Hydrogen actuel par un index JSON de sound library (`OnlineImporter.cpp`).
  Arbitrage à faire au lot 5 : supporter l'ancien flux, le nouvel index, ou les deux.
- **Samples FLAC** : de nombreux kits Hydrogen utilisent du FLAC. Le lot 1 ne lit que
  le WAV (PCM) ; le support FLAC est à prévoir (libFLAC en natif ou décodage Kotlin).
- **NDK** : version épinglée (26.1.10909125) pour des builds reproductibles locales/CI.

## Références

- Code source d'Hydrogen : https://github.com/hydrogen-music/hydrogen
- Format `drumkit.xml` : voir `src/tests/data/drumkits/` dans le dépôt Hydrogen
- Oboe (audio bas latence Android) : https://github.com/google/oboe
