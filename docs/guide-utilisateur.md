# Hydrogenoid — guide d'utilisation

Hydrogenoid est une boîte à rythmes compatible avec [Hydrogen](http://hydrogen-music.org) :
mêmes kits (`.h2drumkit`), mêmes chansons (`.h2song`), mêmes patterns (`.h2pattern`), même
moteur de jeu (couches de vélocité, swing, humanisation…). Elle fonctionne sur Android et sur
PC (Linux, Windows), avec une interface pensée pour le tactile.

---

## 1. Installation

### Android (testé pour un Redmi Note 10 5G, Android 13)

1. Copiez `Hydrogenoid-0.3.0.apk` sur le téléphone (câble USB, mail, cloud…).
2. Ouvrez-le depuis le gestionnaire de fichiers. Android demande d'autoriser l'installation
   d'applications de cette source : acceptez (Paramètres › Applications › Accès spéciaux ›
   Installer des applications inconnues, sur MIUI).
3. Lancez **Hydrogenoid**. Au premier lancement, les kits GMRockKit et TR808 sont installés.

Les mises à jour s'installent par-dessus (même signature) : vos chansons sont conservées.

### Linux (dont Bazzite)

```sh
tar -xzf Hydrogenoid-0.3.0-linux-x64.tar.gz
./Hydrogenoid/installer.sh          # facultatif : copie dans ~/.local/opt + entrée de menu
./Hydrogenoid/bin/Hydrogenoid       # ou lancer depuis le menu des applications
```

Aucun paquet système n'est nécessaire (Java est inclus). Données : `~/.local/share/hydrogenoid`.
Si Hydrogen est installé (paquet, Flatpak ou `~/.hydrogen`), ses kits apparaissent dans
l'onglet **Kit** avec la mention « Hydrogen ».

### Windows

Décompressez `Hydrogenoid-0.3.0-windows-x64.zip`, puis double-cliquez sur
`Hydrogenoid\Hydrogenoid.bat`. Données : `%APPDATA%\Hydrogenoid`.

---

## 2. L'écran principal

**Barre de transport** (en haut) :

| Bouton | Rôle |
|---|---|
| ☰ | Menu : nouvelle chanson, ouvrir, enregistrer, exports (WAV, .h2song, MIDI), imports, MIDI |
| ■ | Arrêt et retour au début |
| ▶ / ❚❚ | Lecture / pause |
| ● | Enregistrement en direct (pads, contrôleur MIDI) |
| Pattern / Chanson | Mode de lecture : le pattern sélectionné en boucle, ou toute la séquence |
| Boucle | Mode chanson : recommence au début à la fin de la séquence |
| Métronome | Clic à chaque temps (accentué sur le premier) |
| − 120 + | Tempo (touchez la valeur pour la saisir) ; **TAP** : tapez le tempo |
| ↶ ↷ | Annuler / rétablir (200 étapes) |

**Onglets** (en bas sur téléphone en portrait, à gauche sinon) : **Pattern**, **Chanson**,
**Pads**, **Mixeur**, **Kit**. Sur un grand écran (PC, tablette), l'onglet Pattern affiche la
chanson au-dessus du pattern, comme dans Hydrogen.

Raccourcis PC : `Espace` lecture/pause, `Ctrl+Z` / `Ctrl+Y` annuler/rétablir, `Ctrl+S` enregistrer.

---

## 3. Éditer un pattern

- **Toucher une case** ajoute une note (vélocité 0,8), toucher une note l'efface.
- **Appui long sur une note** : vélocité, panoramique, décalage (avance/retard), probabilité,
  longueur, hauteur, note-off.
- **Règle** sous la grille : glissez verticalement sur les barres pour régler la vélocité,
  le panoramique, le décalage ou la probabilité des notes de l'instrument sélectionné.
  Repliez-la avec « Règle » pour gagner de la place (téléphone en paysage).
- Les notes sont colorées comme dans Hydrogen : blanc (doux) → bleu → noir → rouge (fort).
- **Taille** : signature du pattern (4/4, 3/4, 7/8…) ; **Grille** : résolution (1/4 à 1/64,
  triolets) ; loupes : zoom.
- **Nom de l'instrument** (colonne de gauche) : touchez pour l'écouter ; appui long pour
  remplir la ligne (chaque temps, croche, double croche), l'effacer, ou apprendre sa note MIDI.
- **M / S** : mute / solo de l'instrument.
- Boutons **+ / copier / poubelle** : nouveau pattern, dupliquer, supprimer. Menu ⋮ : renommer,
  effacer, aligner sur la grille, mode « patterns empilés », import/export `.h2pattern`.

En lecture, choisir un autre pattern le fait démarrer à la fin du pattern en cours (comme Hydrogen).

---

## 4. Construire la chanson

Onglet **Chanson** : chaque ligne est un pattern, chaque colonne une mesure.

- Touchez une case pour placer ou retirer un pattern (plusieurs patterns peuvent jouer ensemble).
- Touchez la **règle** (numéros de colonnes) pour lire à partir de cette colonne ;
  **appui long** pour insérer, dupliquer ou supprimer une colonne, ou placer un **changement de
  tempo** (activez « Timeline » pour qu'ils soient pris en compte).
- Appui long sur un nom de pattern : renommer, dupliquer, supprimer, déplacer.
- Passez en mode **Chanson** dans la barre de transport pour jouer la séquence.

---

## 5. Pads et enregistrement en direct

Onglet **Pads** : 16 pads comme sur la DR-101 (le pad 1 en bas à gauche). La force dépend de
l'endroit où vous frappez (haut = fort, bas = doux) ou d'une **vélocité fixe**.

Pour enregistrer : mettez en lecture (mode Pattern), activez ● puis jouez ; les frappes sont
calées sur la grille choisie dans l'éditeur de pattern. Toute la prise s'annule en une fois (↶).

---

## 6. Mixeur et effets

Chaque tranche : **FX**, panoramique, fader (double-touche = 0 dB), vu-mètre, **M**, **S**,
écoute ▶. Le bouton **FX** ouvre les effets de la piste :

- **Compresseur** : seuil, taux, attaque, relâchement, genou, gain de compensation, avec la
  réduction de gain affichée en direct.
- **Réverb** : taille de la pièce, amortissement, niveau d'effet, son direct, largeur stéréo,
  pré-délai.

La tranche **Maître** contient le volume général, le **limiteur** (évite la saturation en
sortie et à l'export), le **swing**, l'**humanisation** (temps et vélocité) et le volume du
métronome. Les réglages d'effets sont enregistrés dans le `.h2song` (Hydrogen les ignore sans
erreur).

---

## 7. Kits et instruments

Onglet **Kit** :

- **Importer .h2drumkit / .zip** : les kits d'Hydrogen s'importent tels quels (WAV, FLAC, OGG,
  AIFF). **Importer un dossier** : un dossier contenant un `drumkit.xml`.
- **Charger** remplace les sons de la chanson ; les notes sont gardées (le 1er instrument du
  nouveau kit reprend les notes du 1er de l'ancien, etc.).
- **Exporter** crée un `.h2drumkit` réutilisable dans Hydrogen.
- **Instrument** : note MIDI (+ Apprendre), gain, hauteur, sensibilité à la vélocité, stop note,
  groupe d'étouffement (charleston ouverte/fermée), choix de l'échantillon (vélocité, tour de
  rôle, aléatoire), enveloppe ADSR, filtre passe-bas résonant, liste des couches.

---

## 8. Fichiers : Hydrogen et MIDI

- **Ouvrir…** : chansons de l'application, ou import d'un `.h2song` (Hydrogen 0.9 à 2.0) ou d'un
  fichier MIDI. Les échantillons sont retrouvés par le nom du kit : installez d'abord le kit
  utilisé par la chanson.
- **Enregistrer** : dans l'application. **Exporter le .h2song…** : pour l'ouvrir dans Hydrogen
  sur PC (format 1.2.7).
- **Exporter en MIDI…** : une piste par instrument, notes de batterie General MIDI sur le canal 10
  (note MIDI de chaque instrument), tempo et changements de tempo inclus.
- **Importer un fichier MIDI…** : chaque mesure devient un pattern, les mesures identiques
  partagent le même pattern ; les notes sont associées aux instruments par leur note MIDI, puis
  par leur nom (kick, snare, hat…). Les notes sans instrument sont signalées.

La sauvegarde automatique protège votre travail : à la réouverture, la session reprend là où
elle en était.

---

## 9. Utiliser la Swissonic DR-101

La DR-101 envoie le MIDI de ses pads par son port **USB-C** (elle n'a pas d'entrée MIDI :
Hydrogenoid ne peut pas la piloter, mais peut être joué par elle et suivre son horloge).

1. **Branchement** : sur le téléphone, câble USB-C ↔ USB-C (ou adaptateur OTG) ; sur PC, câble
   USB. Alimentez la DR-101 par piles si le téléphone ne la fournit pas assez.
2. Menu ☰ › **MIDI et synchronisation…** : touchez la DR-101 dans la liste.
3. Frappez un pad : la note reçue s'affiche (« Dernière note reçue »).
4. **Associer les pads aux instruments** : onglet Kit › Instrument › **Apprendre**, puis frappez
   le pad voulu. Vous pouvez aussi régler la note de chaque pad sur la DR-101 (menu *User Map*)
   pour suivre la norme General MIDI (36 = grosse caisse, 38 = caisse claire, 42 = charleston
   fermée…), déjà utilisée par les kits fournis.
5. Canal : laissez « Tous », ou choisissez celui réglé sur la DR-101 (*MIDI Out CH*).
6. **Synchro** : activez « Suivre le tempo de l'horloge MIDI » et « Suivre Start/Stop » ;
   si la DR-101 émet une horloge, Hydrogenoid démarre avec elle et prend son tempo (⏱ s'affiche
   à côté de la position). Le manuel de la DR-101 ne le précise pas : à essayer. Le réglage
   **Décalage** compense un léger retard entre les deux machines.

---

## 10. Sortir une piste stéréo vers l'enregistreur multipiste

### A. Par fichier WAV (recommandé pour les prises définitives)

1. Menu ☰ › **Exporter l'audio (WAV)…**
   - mode **Chanson** : toute la séquence ; mode **Pattern** : le pattern répété N fois ;
   - **Fréquence** et **format** : ceux du projet de l'enregistreur (souvent 44,1 kHz ou
     48 kHz, 24 bits ; 16 bits pour les appareils plus anciens) ;
   - **Traîne** : durée gardée après la fin pour les résonances (0 = coupe pile sur la mesure,
     pratique pour caler des boucles) ;
   - **Aussi une piste par instrument** : un WAV par instrument en plus, pour mixer la batterie
     sur plusieurs pistes de l'enregistreur.
2. Choisissez où enregistrer (sur Android : n'importe quel dossier, carte SD comprise).
3. Copiez le fichier sur la carte SD de l'enregistreur et importez-le sur deux pistes (L/R)
   ou sur une piste stéréo. Le fichier commence exactement au premier temps : calez-le au début
   d'une mesure du projet.

Sur PC, la même chose en ligne de commande :
`Hydrogenoid --render chanson.h2song batterie.wav --rate 48000 --bits 24 --tail 3`.

### B. En direct (répétitions, jeu live)

- **Téléphone** : prise casque 3,5 mm du Redmi → câble « mini-jack stéréo vers 2 jacks
  6,35 mm » → deux entrées ligne de l'enregistreur (gauche/droite, panoramique L/R).
- Volume du téléphone vers 80 %, réglez le gain des entrées de l'enregistreur pour des crêtes
  vers −12 dBFS ; gardez le **limiteur** du maître actif.
- Activez le mode avion / Ne pas déranger pour éviter les bruits de notification.
- L'écran reste allumé pendant la lecture (MIUI arrête les applis en arrière-plan : laissez
  Hydrogenoid au premier plan pendant une prise).
- Pour caler une prise sur un projet existant, lancez la lecture en même temps que
  l'enregistrement (ou enregistrez un compte avec le métronome sur une piste à part).

---

## 11. Limites connues de la version 0.3.0

- Pas encore d'éditeur d'échantillons (bouclage, enveloppes, Rubber Band d'Hydrogen) : ces
  réglages sont conservés dans les fichiers mais pas appliqués.
- Les effets LADSPA d'Hydrogen ne sont pas joués (remplacés par le compresseur et la réverb par
  piste) ; l'automation de vélocité du mode chanson est conservée mais pas jouée.
- Les composants multiples par instrument (Hydrogen 1.x) sont joués ensemble avec leurs volumes ;
  ces volumes ne sont pas encore réglables dans l'interface.
- Android : pas de lecture garantie écran éteint ou appli en arrière-plan.
- Le swing n'est pas plafonné comme dans Hydrogen (qui le sature aux tempos lents).
