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

Lot en cours de validation :

- Lot 3 — mode chanson (grille de patterns, lecture simultanée par colonne)

Lots à venir :

- Lot 4 — effets audio (COMP, EQ et REV)
- Lot 5 — format .h2song (lecture/écriture)
- Lot 6 — support des samples FLAC
- Lot 7 — import de kits en ligne
- Lot 8 — MIDI

## Limites connues du lot 2

- **Patterns dynamiques** : un pattern au premier lancement, avec ajout et
  suppression dans la barre du haut ; le mode chanson qui les enchaînera arrive
  au lot 3. Les anciennes sauvegardes sont restaurées avec leur nombre de
  patterns d'origine.
- **Persistance locale** : les patterns, le tempo, le pattern courant et le
  dernier kit sont restaurés au relancement. Ils sont aussi **conservés lors
  d'un changement de kit** : comme dans Hydrogen, une note est attachée à la
  *position* de l'instrument (changer de kit change les sons, pas le rythme) ;
  les colonnes au-delà du nouveau nombre d'instruments sont tronquées.
- **Importer un kit interrompt puis reprend automatiquement la lecture** si
  elle était en cours (redémarrage au début du pattern, avec le nouveau kit).
- Grille en **doubles-croches** : signatures de 1/4 à 12/16, 1 à 4 mesures
  (192 étapes max), une note par instrument et par étape.
- Pas de **swing**.
- Le suivi visuel de la lecture interroge le moteur toutes les 60 ms (indicatif) ;
  le déclenchement audio, lui, est sample-accurate dans le callback natif.
- Changer de **signature** ou de nombre de mesures **arrête le transport**
  (choix de simplicité, à réévaluer) ; changer de **pattern** pendant la lecture
  ne l'interrompt plus : le nouveau pattern prend le relais à la prochaine boucle.
- **Enregistrement quantifié** : armez le bouton ● puis frappez les pads pendant
  la lecture ; l'appui long sur ● règle la quantization (pas, 1/8, 1/4, 1/2,
  mesure). Le bouton ● arme/désarme sans lancer la lecture ; Stop désarme.

## Lot 3 — mode chanson (0.7.0, en validation)

- Onglet **Chanson** avec une grille d’une ligne par pattern, vide au premier
  lancement. Le bouton + ajoute une colonne contenant le pattern courant ; un clic
  sur une cellule ajoute ou retire ce pattern de la colonne. Les boutons ◀ ▶ ✕
  déplacent ou suppriment la colonne sélectionnée.
- Les patterns d’une colonne **commencent ensemble et jouent une seule fois**.
  Le moteur reçoit un segment composite dont la longueur est celle du pattern le
  plus long : les patterns plus courts se taisent à leur fin, puis la colonne
  suivante démarre sample-accurate. Si deux patterns frappent le même instrument
  au même pas, la vélocité maximale est conservée.
- Playhead sur la colonne et barre de progression commune. Le métronome suit la
  signature du pattern le plus long. La lecture **s’arrête à la fin de la dernière
  colonne** ; Pause/Reprise et Stop sont conservés.
- Les modifications de la grille arrêtent le transport. Changer entre les onglets
  Pattern et Chanson change de mode et arrête également la lecture ; Pads et
  Mixeur peuvent être consultés sans interrompre le mode courant.
- Persistance locale dans `song.txt` au format v2, distincte du futur `.h2song`.
  Les anciennes timelines v1 sont migrées en développant leurs répétitions en
  colonnes successives. Les références suivent les insertions/suppressions de
  patterns ; un pattern utilisé par la chanson reste protégé contre la suppression.
- Limites du MVP : 128 colonnes maximum, au moins un pattern par colonne, pas de
  départs décalés ou de chevauchement entre colonnes, pas d’édition des notes dans
  la grille et pas de boucle automatique de la chanson.

## Correctifs 0.6.1

- **Patterns renommables** : appui long sur le bouton du pattern courant pour
  saisir un nom de 32 caractères maximum ; un appui simple ouvre toujours le
  sélecteur. Laisser le nom vide restaure « Pattern X ».
- Les noms apparaissent dans les sélecteurs et la grille de chanson, sont
  sauvegardés dans `patterns.txt` (format v2) et ne interrompent pas la lecture.
  Les sauvegardes v1 restent compatibles.

## Correctifs 0.5.5

- **Play/Pause fusionnés** : un seul bouton affiche ▶ avec filigrane jaune hors
  lecture et ❚❚ avec fond jaune pendant la lecture ; Stop et Record restent
  indépendants. Signature et tempo sont déplacés dans la barre de transport.
- **Patterns à la demande** : la liste commence avec un pattern, le bouton +
  insère un pattern vide après le courant en reprenant sa signature, et ✕ efface
  les notes ou supprime le pattern s'il est déjà vide. Le dernier pattern ne
  peut pas être supprimé. La taille de la liste est persistée sans changer le
  format de sauvegarde.
- **Métronome limité à la lecture** : suppression du clic libre lorsque le
  transport est arrêté ou en pause ; le clic en cours est également coupé à la
  pause et au stop.

## Correctifs 0.5.4

- **Bouton Lecture à deux états** (comme record) : filigrane jaune à l'arrêt
  (`bg_button_play_idle`), fond jaune clair en lecture (`bg_button_play`,
  glyphe noir) ; la pause est traitée comme « arrêté ».
- **Métronome sur appui long du bouton de tempo** : clic synthétisé dans le
  moteur natif (sinusoïde à décroissance exponentielle, aucun sample à charger),
  **accentué sur le premier temps de chaque mesure**. Calé sur le transport
  pendant la lecture (sample-accurate), **libre quand le transport est arrêté
  ou en pause** pour régler le tempo sans lancer de pattern. La durée d'un
  temps suit la signature (16/denominator étapes par temps, numerator temps
  par mesure) et le BPM courant. Bouton BPM sur fond vert tant que le
  métronome est actif, Toast de confirmation à chaque bascule.

## Correctifs 0.5.3

- **Inscriptions enfin visibles** (◀ ▶ ✕, S/M, COMP/SAT/REV) : cause racine
  identifiée dans les styles Material3 — `m3_btn_padding_left/right = 24dp`
  s'appliquaient en plus de nos styles, laissant une zone de texte négative sur
  les boutons étroits (44dp pour les flèches, ~35dp pour S/M). Les styles
  `TransportButton`/`SmallButton` fixent maintenant le padding (4dp horizontal,
  0 vertical). Les boutons larges (Pattern X, signature, BPM, pads) étaient
  épargnés, d'où des symptômes trompeurs lors des itérations précédentes.
- **Symboles de transport restaurés** (▶ ❚❚ ■ ●, plus de rendu emoji) avec des
  tailles par bouton harmonisées (20/11/14/26sp) ; **lecture sur fond jaune**.
- **Changement de pattern sans coupure** : pendant la lecture, le nouveau
  pattern est uploadé dans un buffer dédié du moteur natif et appliqué
  sample-accurate à la fin de la boucle courante (`nativeCommitPendingPattern`
  + bascule dans `onAudioReady`). Les éditions de notes pendant l'attente
  visent le buffer en attente ; Stop annule la bascule.
- **Solo sur fond jaune, Mute sur fond rouge** (discret au repos, franc engagé,
  comme le bouton record).
- **Paysage** : potentiomètre de pan réduit (52 → 40dp) pour donner de la
  hauteur au slider de volume, barre d'onglets ramenée à 40dp, **barre d'état
  masquée** (plein écran) ; retour à la normale en portrait.

## Correctifs 0.5.2

- **Rotation sans coupure** : `configChanges` au manifeste et rattachement des
  vues dans `onConfigurationChanged` — le moteur audio, le kit et la lecture en
  cours survivent au changement d'orientation (l'onglet courant aussi).
- **Inscriptions visibles** sur les petits boutons (◀ ▶ ✕, S/M) : les insets et
  largeurs minimales par défaut de MaterialButton écrasaient leur contenu ;
  styles `TransportButton` / `SmallButton` avec `android:inset* = 0dp` et
  `minWidth = 0dp`.
- **Barres supérieures harmonisées** : hauteur fixe 40dp pour tous les boutons,
  glyphes média ▶ ⏸ ⏹ ⏺ en présentation texte (tailles cohérentes).
- **Enregistrement** : fond rouge discret désarmé, rouge franc armé ; arme/désarme
  sans démarrer la lecture ; Stop désarme également.
- **« Pattern X » sur une ligne** (singleLine + ellipsize) en portrait comme en
  paysage.

## Correctifs 0.5.1

- **Rotation** : le kit courant est restauré via son chemin relatif complet
  (les .h2drumkit imbriqués dans un sous-dossier ne rebasculent plus sur le kit
  démo).
- **Thème forcé sombre** et tint Material neutralisé sur les boutons de
  transport : fini le fond violet du bouton d'enregistrement (neutre désarmé,
  rouge armé) et les inscriptions invisibles.
- Pictogrammes de transport agrandis (20sp), indications **L / R** autour des
  potentiomètres de pan, effets COMP/SAT/REV déplacés sous le pan et au-dessus
  de Solo/Mute, rayons de coins réduits hors barres supérieures (pads, strips).

## Interface (depuis la 0.5.0)

- **Orientation libre** : une barre unique en paysage, deux barres en portrait
  (transport/signature/tempo, puis sélection des patterns). Boutons de transport
  personnalisés à coins arrondis, enregistrement sur fond rouge.
- **Effacer** : croix ✕ à côté du sélecteur de pattern (avec confirmation).
- **Playhead synchronisé** image par image (Choreographer), sans rebind.
- **Pinch-to-zoom horizontal** sur la grille (16 étapes visibles par défaut).
- **Panneau vélocité** allégé (pas de bouton Supprimer, largeur réduite) ;
  suppression par second clic sur la cellule.
- **Onglets du bas façon tabs** : Pads / Pattern / Chanson / Mixeur.
- **Pads carrés**.
- **Mixeur console** : strips verticaux délimités (nom vertical, volume,
  potentiomètre de pan, placeholders COMP/SAT/REV, solo S / mute M) ; premier
  strip = piste maître avec bouton **S/M** (stéréo → mono, natif) ; solo natif.
- **Persistance locale** (`patterns.txt`, format dédié sans lien avec le lot 5) :
  patterns, tempo, pattern courant et dernier kit restaurés au lancement.

## Interface (0.4.x, historique)

- **Orientation verrouillée en paysage** (`sensorLandscape`), pensée pour des
  écrans de 6" : barre de transport **sur une seule ligne** (lecture / pause /
  stop / enregistrement, sélecteur de pattern ◀ Pattern n ▶, signature et BPM
  réglables au clic), boutons compacts pour maximiser la hauteur de la grille.
- **Barre du kit** (nom + imports dossier / fichier) visible **uniquement dans
  l'onglet Pads**.
- **Onglets du bas** : Pattern / Chanson (grille ajoutée au lot 3) /
  Mixeur / Pads.
- **Grille du séquenceur** : clic sur une cellule = sélection + création de la
  note si vide (avec aperçu sonore) + **panneau vertical de vélocité à droite**
  (slider, suppression, croix de fermeture) ; **second clic sur la cellule
  sélectionnée = suppression de la note**.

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
