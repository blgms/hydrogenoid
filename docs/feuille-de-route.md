# Feuille de route

Améliorations prévues après la 0.4.0, de la plus utile à la plus lourde. Chaque ligne renvoie à son
ticket sur le dépôt [totorock-91/hydrogenoid](https://github.com/totorock-91/hydrogenoid/issues), où se
suit l'avancement.

## 1. Vérifier que tout marche vraiment

| Ticket | Sujet | Effort |
|---|---|---|
| [#1](https://github.com/totorock-91/hydrogenoid/issues/1) | Séance de test sur le vrai matériel (Redmi Note 10 5G, DR-101, DP-008EX) avec export du journal | une séance |
| [#2](https://github.com/totorock-91/hydrogenoid/issues/2) | Lancer l'APK dans un émulateur Android à chaque push (démarrage, frappes aléatoires) | petit |

## 2. Performance (gains rapides)

| Ticket | Sujet | Effort |
|---|---|---|
| [#3](https://github.com/totorock-91/hydrogenoid/issues/3) | APK plus léger : R8 (minification, réduction des ressources) | petit |
| [#4](https://github.com/totorock-91/hydrogenoid/issues/4) | Fil audio protégé des nombres dénormaux (pics de CPU sur PC) | petit |
| [#5](https://github.com/totorock-91/hydrogenoid/issues/5) | Échantillons 16 bits gardés en 16 bits : moitié moins de mémoire | moyen |
| [#6](https://github.com/totorock-91/hydrogenoid/issues/6) | Ne plus redessiner toute l'interface à chaque note MIDI reçue | petit |

## 3. Fonctions pour le musicien

| Ticket | Sujet | Effort |
|---|---|---|
| [#7](https://github.com/totorock-91/hydrogenoid/issues/7) | Lecture en arrière-plan sur Android (écran éteint) | moyen |
| [#8](https://github.com/totorock-91/hydrogenoid/issues/8) | Décompte d'une mesure avant la lecture ou l'enregistrement | petit |
| [#9](https://github.com/totorock-91/hydrogenoid/issues/9) | Latence réglable et affichée, choix de la sortie audio sur PC | moyen |
| [#10](https://github.com/totorock-91/hydrogenoid/issues/10) | Patterns et chansons en ligne (dépôt d'Hydrogen) | moyen |
| [#11](https://github.com/totorock-91/hydrogenoid/issues/11) | DR-101 : choisir directement un pattern depuis un pad | petit |
| [#12](https://github.com/totorock-91/hydrogenoid/issues/12) | DR-101 : préréglage des pads d'après les notes réelles (après le test) | petit |

## 4. Gros chantiers

| Ticket | Sujet | Effort |
|---|---|---|
| [#13](https://github.com/totorock-91/hydrogenoid/issues/13) | Éditeur d'échantillons (bornes, boucles, enveloppes) | gros |
| [#14](https://github.com/totorock-91/hydrogenoid/issues/14) | Automation de vélocité du mode chanson | moyen |
| [#15](https://github.com/totorock-91/hydrogenoid/issues/15) | Découper `AppController` en modules | moyen |

## 5. Outillage et qualité

| Ticket | Sujet | Effort |
|---|---|---|
| [#16](https://github.com/totorock-91/hydrogenoid/issues/16) | Mettre à jour les actions GitHub obsolètes | petit |
| [#17](https://github.com/totorock-91/hydrogenoid/issues/17) | Releases construites et signées automatiquement à chaque tag | moyen |
| [#18](https://github.com/totorock-91/hydrogenoid/issues/18) | Sanitizers (ASan, TSan) et fuzzing des lecteurs de fichiers | moyen |

## 6. Avec blgms

| Ticket | Sujet | Effort |
|---|---|---|
| [#19](https://github.com/totorock-91/hydrogenoid/issues/19) | Reprendre les idées de la PR blgms/hydrogenoid#2 dans la nouvelle architecture | moyen |
| [#20](https://github.com/totorock-91/hydrogenoid/issues/20) | Numéros de version alignés (prochaine version de la refonte : 0.5.0) | petit |
