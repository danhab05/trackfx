# TrackFX — contre-la-montre sur le circuit de Monaco (Java / JavaFX)

Jeu de course en solo : un tour chronométré le plus vite possible, sur un ovale d'entraînement puis sur le
circuit de Monaco. Il y a aussi trois circuits bonus : Autriche, Las Vegas et Abou Dabi.
C'est le portage en Java/JavaFX du jeu web FwanTrack ([fwantrack.app.danhabib.dev](https://fwantrack.app.danhabib.dev)).

Équipe : Tobie ETTINGER · Dan HABIB · Dilane JENNAH · Ouziel OHNONA

## Télécharger

Les versions prêtes à jouer sont dans les **Releases** du dépôt GitHub. Chaque fichier embarque son Java : rien d'autre
à installer.

| Système | Fichier |
|---|---|
| Windows | `TrackFX-<version>-windows-installer.exe` (installation sans droits administrateur) ou `…-windows-portable.zip` (dézipper, puis lancer `TrackFX.exe`) |
| Mac Apple Silicon (M1 et suivants) | `TrackFX-<version>-macos-apple-silicon.dmg` |
| Mac Intel | `TrackFX-<version>-macos-intel.dmg` |

- **Windows :** l'exécutable n'est pas signé. Si SmartScreen affiche « Windows a protégé votre ordinateur », cliquer
  sur *Informations complémentaires* puis *Exécuter quand même*.
- **Mac :** ouvrir le `.dmg` et glisser TrackFX dans Applications. L'application n'est pas notarisée par Apple, donc
  macOS la bloque à la première ouverture. Deux façons de l'autoriser :
  - Réglages Système > Confidentialité et sécurité > *Ouvrir quand même* ;
  - ou, dans le Terminal : `xattr -dr com.apple.quarantine /Applications/TrackFX.app`.

  Sur Mac, la manette n'est pas gérée : elle passe par XInput, propre à Windows.

Les paquets sont construits par GitHub Actions (`.github/workflows/release.yml`) à chaque release publiée, avec
`jpackage` sur Windows et sur macOS. L'icône est dans `packaging/`.

## Lancer le jeu

Il faut un JDK 22 ou plus récent (25 LTS conseillé) : la manette est lue par l'API native de Java (`java.lang.foreign`),
stable depuis Java 22. Maven n'a pas besoin d'être installé : le wrapper `mvnw` le télécharge au
premier lancement.

| Pour… | Windows | macOS / Linux |
|---|---|---|
| jouer | `mvnw.cmd javafx:run` | `./mvnw javafx:run` |
| construire le jar autonome | `mvnw.cmd package` | `./mvnw package` |
| lancer le jar construit | `java -jar target/trackfx.jar` | `java -jar target/trackfx.jar` |

Le jar autonome inclut JavaFX pour la plateforme de la machine qui l'a construit.

Dans IntelliJ IDEA : ouvrir `pom.xml` comme projet, puis lancer `trackfx.Launcher`. Il faut passer par
`Launcher` et non par `TrackFxApp` : c'est ce qui évite l'erreur « JavaFX runtime components are missing ».

`F11` bascule en plein écran.

## Commandes

| Touche | Action |
|---|---|
| ↑ / Z (W) | accélérer |
| ↓ / S | freiner, puis marche arrière |
| ← → / Q D (A D) | tourner |
| Entrée | replacer la voiture au dernier point de passage |
| R | recommencer le tour |
| C | changer de caméra : poursuite, poursuite lointaine, embarquée, hélico, caméras TV |
| G | afficher ou masquer le fantôme |
| L | afficher ou masquer la trajectoire idéale |
| N | afficher ou masquer la mini-carte |
| M | couper ou rétablir le son |
| H | masquer le HUD |
| V | revoir le dernier tour, ou le record |
| Échap / P | pause |

Pendant un replay :

| Touche | Action |
|---|---|
| Espace | pause |
| ← → | vitesse, de ×1/8 à ×8 |
| C | changer de caméra |
| R | revoir depuis le début |
| Échap | quitter le replay |

### Manette

Une manette Xbox, ou toute manette XInput, se branche et se joue directement sous Windows, sans réglage. Elle est
détectée même si on la branche en cours de partie.

| Bouton | En course | Menus, pause, résultats | Replay |
|---|---|---|---|
| RT | accélérer (dosé) | | |
| LT | freiner, puis marche arrière (dosé) | | |
| Stick gauche / croix | tourner (angle de volant dosé) | choisir un élément | vitesse (croix ← →) |
| A | replacer la voiture au dernier point de passage | valider | pause |
| B | afficher ou masquer le fantôme | retour | quitter |
| X | revoir le dernier tour | | |
| Y | changer de caméra | | changer de caméra |
| View | recommencer le tour | | revoir depuis le début |
| Start | pause | reprendre | quitter |
| LB / RB | | | vitesse |

Le volant et les pédales dosés passent dans la simulation comme les touches du clavier (bit `INPUT_ANALOG` de
`Car`) : un tour à la manette est donc tout aussi déterministe et se revoit en replay. Au clavier, rien ne change :
les replays restent ceux du jeu web.

Sous macOS et Linux, la manette n'est pas gérée (XInput est propre à Windows) : le jeu se joue au clavier.

## Ce que couvre le cahier des charges

- **Conduite au clavier.** La physique est simplifiée mais crédible :
  - accélération, freinage et appui aérodynamique ;
  - braquage qui diminue avec la vitesse, adhérence limitée et glisse ;
  - herbe et gravier qui ralentissent ;
  - collisions avec les murs et les rails.
- **Circuits.** D'abord l'ovale, pour prendre la voiture en main, puis Monaco, reconstitué à partir des données
  OpenStreetMap avec son relief, ses immeubles, le port, le tunnel et les rails.
- **Chronométrage complet.**
  - Temps au tour, trois secteurs et points de passage intermédiaires.
  - Écart en direct avec le meilleur tour.
  - Couleurs façon télévision : violet pour le meilleur absolu, vert pour le meilleur de la session, jaune sinon.
  - Le tour est annulé si l'on coupe une chicane, si l'on sort des limites de piste ou si l'on entre aux stands.
- **HUD.**
  - Chrono, vitesse, rapport engagé, LED de régime, pédales et secteurs.
  - Tour de chronométrage avec les temps réels des qualifications.
  - Messages de la direction de course.
  - Mini-carte.
- **Fantôme du meilleur tour et mode replay.** Le fantôme est rejoué en même temps que le tour en cours.
  Le replay peut être ralenti ou accéléré et se regarde en caméras TV.
- **Meilleurs temps et classement local.**
  - Top 10 par circuit et par type de départ (arrêté ou lancé).
  - Meilleurs secteurs et tour idéal.
  - Chaque temps du classement se revoit en replay.
- **Menus.** Accueil, choix du circuit, classement, pause, résultats du tour et options. Les options règlent :
  - le nom du pilote et la couleur de la voiture ;
  - le type de départ et la caméra ;
  - le champ de vision ;
  - le fantôme, la trajectoire idéale et la mini-carte ;
  - le son et le volume.
- **Optionnel.**
  - Plusieurs vues caméra, dont une vue embarquée à travers le halo.
  - Affichage de la trajectoire idéale en 3D (touche L) et de la trajectoire suivie sur la mini-carte.
  - Son moteur.

- **Modélisation 3D dans Blender.** La monoplace est modélisée dans Blender (voir la section suivante). Elle sert
  en jeu, pour le fantôme et dans la vitrine de l'écran d'accueil.

Ce qui n'est pas fait : le multijoueur en réseau, optionnel dans le cahier des charges.

## Modèle 3D (Blender)

![Aperçu Blender de la monoplace](blender/preview.png)

La monoplace reprend la forme et les couleurs de la Red Bull RB22 de 2026 :

- cotes du règlement 2026 : empattement 3,40 m, voie 1,56 m, jantes de 18 pouces ;
- livrée bleu nuit satinée avec le nez jaune et des touches de rouge ;
- les logos de la livrée Oracle Red Bull Racing : taureaux Red Bull sur le capot moteur et le nez, « Red Bull » sur
  les dérives arrière, ORACLE sur les pontons et le volet arrière, ovale Ford sur la prise d'air.

La carrosserie compte environ 36 000 triangles. Elle comprend :

- la coque, le nez long et bas à pointe jaune, l'habitacle, le volant et le casque du pilote ;
- le halo peint et la prise d'air triangulaire au-dessus du pilote ;
- les pontons à entrée d'air « boîte aux lettres », creusés dessous, avec leurs ouïes ;
- le capot moteur serré et le petit aileron requin de 2026 ;
- l'aileron avant 2026 avec son volet mobile, ses dérives et les supports du nez ;
- l'aileron arrière avec dérives galbées, volet mobile rouge, col de cygne et feu de pluie (pas de beam wing en 2026) ;
- le fond plat, le diffuseur, les suspensions carénées et les rétroviseurs ;
- des roues de 18 pouces : pneu bombé à bande rouge, jante à 10 branches et disque de frein.

| Fichier | Rôle |
|---|---|
| `blender/build_car.py` | script Blender (Python) qui construit tout le modèle |
| `blender/trackfx_car.blend` | la scène Blender, à ouvrir et modifier |
| `blender/preview.png` | rendu Eevee de l'aperçu |
| `src/main/resources/trackfx/models/*.obj` et `*.mtl` | exports lus par le jeu (`render/ObjModel`) |

Pour régénérer le modèle, avec Blender 4.5 LTS ou plus récent, depuis la racine du projet :

```
blender --background --python blender/build_car.py
```

Le script réécrit les exports, le `.blend` et l'aperçu.

Pour retoucher la voiture à la main dans le `.blend`, réexporter les objets en OBJ avec ces réglages :

- Fichier > Exporter > Wavefront (.obj)
- Forward axis : **Y**, Up axis : **Z**
- Coché : *Triangulated Mesh*, *Normals*, *Materials*

Le repère Blender est X vers l'avant, Y vers la gauche, Z vers le haut, origine au sol au milieu des essieux.

Les noms de matériaux comptent :

- `livery` et `livery_dark` prennent la couleur de voiture choisie dans les options ;
- les autres matériaux (carbon, accent, rb_yellow, helmet, tyre, band, rim…) gardent la couleur définie dans Blender.
- les matériaux `decal_<logo>` sont les logos : le jeu les peint avec `textures/logos/<logo>.png` (fond transparent).
  Le script les projette sur la carrosserie lissée, 6 mm au-dessus de la peinture.

La couleur par défaut est le bleu RB22 (`#1b2b57`), la première des couleurs proposées dans les options.

### Monuments de Monaco (Blender)

![Monuments de Monaco modélisés dans Blender](blender/monaco_preview.png)

Les monuments visibles depuis la piste sont modélisés à part dans Blender, à leurs proportions réelles :

- **Casino de Monte-Carlo** : pavillon central à colonnes et horloge, tours jumelles à dômes vert-de-gris, ailes à
  arcades, balustrade, combles en cuivre ;
- **palace Belle Époque** (Hôtel de Paris, Café de Paris) : arcades en pierre, balcons en fer forgé, rotonde d'angle
  à dôme, mansarde d'ardoise à lucarnes ;
- **chapelle Sainte-Dévote** (virage 1) : nef ocre, portail et rosace, clocher, abside ;
- **Palais princier** : corps de logis, tours et parapets crénelés.

| Fichier | Rôle |
|---|---|
| `blender/build_monaco.py` | script Blender qui construit les monuments |
| `blender/monaco_landmarks.blend` | la scène Blender, à ouvrir et modifier |
| `blender/monaco_preview.png` | rendu Eevee de l'aperçu |
| `src/main/resources/trackfx/models/monaco/*.obj` et `*.mtl` | exports lus par le jeu (`render/Landmarks`) |

Pour les régénérer : `blender --background --python blender/build_monaco.py`.

Le jeu pose chaque monument sur l'emprise OpenStreetMap du bâtiment réel, à la place du bloc généré : il l'ajuste au
plus petit rectangle qui contient l'emprise, tourne la façade vers la piste (vers le centre de la place pour le
Casino, l'Hôtel de Paris et le Café de Paris) et le pose au niveau du terrain devant la façade.

Les noms de matériaux décident des textures photographiques : `plaster_*` (enduit), `stone_*` (pierre de taille),
`roof_tiles`, `roof_slate`, `roof_copper`, `gold`, `glass`, `iron`, `door`. Les coordonnées de texture sont
projetées en mètres (1 unité = 3 m).

## Architecture

```
src/main/java/trackfx/
  Launcher, TrackFxApp   démarrage, passage des menus au jeu, chargement en tâche de fond
  sim/        simulation : Track, Car (physique), Race (déroulé du tour), Replay, RacingLine, Autopilot, Gearbox
  timing/     secteurs, couleurs, formats de temps, écart en direct (LapTrace)
  data/       circuits (Circuit, OvalTrack), décor (SceneData), réglages, records
  render/     3D JavaFX : WorldView (monde), TrackView (piste), SceneryView (décor), CarModel (voiture Blender),
              ObjModel (chargeur OBJ/MTL), CameraRig, Textures, PhotoTextures (photos Poly Haven),
              RivieraBuildings (immeubles de Monaco modélisés), Landmarks (monuments Blender), Occluders (ombres
              des façades), Haze (brume)
  game/       GameView (boucle de jeu, fantôme, replay, pause, résultats), Hud, Input (clavier), Gamepad (manette XInput)
  audio/      EngineSound (boucles de moteur échantillonnées, mélangées selon le régime)
  ui/         MenuView (accueil, circuits, classement, options, chargement), CarShowcase (vitrine 3D)
src/main/resources/trackfx/
  models/     monoplace et monuments de Monaco (monaco/) exportés de Blender (OBJ + MTL)
  textures/   textures photographiques Poly Haven (CC0) : couleur et relief, 1K
  tracks/     circuits et décors en JSON, générés depuis OpenStreetMap par le projet web
  audio/      banque de sons du moteur
  style.css   thème des menus
blender/      scripts de modélisation (voiture, monuments), scènes .blend et aperçus
```

### Simulation déterministe

La simulation avance par pas fixes de 1 ms, découplés de l'affichage. Elle n'utilise que des opérations
flottantes exactes en IEEE : + − × ÷ et √, sans fonction trigonométrique de la bibliothèque. Un tour est donc
entièrement défini par les instants où l'on appuie et relâche les touches.

Un replay ne stocke donc que les changements de touches : quelques kilo-octets pour un tour joué au clavier.
Le fantôme et le replay ne sont qu'une seconde course re-simulée avec ces touches. Les replays utilisent le même format que le jeu web.

### Données enregistrées

- Classement local et replays : `~/.trackfx/records.json`
- Réglages : `~/.trackfx/settings.properties`

## Tests

`trackfx.SimCheck` vérifie la simulation sans affichage. Sur chaque circuit et pour les deux types de départ :

1. le pilote automatique boucle un tour ;
2. le tour est rejoué depuis son replay encodé ;
3. on vérifie que le temps et la position finale sont identiques au tour d'origine ;
4. le même tour piloté en commandes de manette (analogiques à fond de course) doit donner exactement le même temps, et
   son replay doit se relire à l'identique.

Pour le lancer :

```
mvnw.cmd compile
java -cp target/classes trackfx.SimCheck
```

Le jeu accepte aussi un script de test (`-Dtrackfx.script=…`). Il sert à enchaîner des actions sans
intervention et à enregistrer des captures d'écran : afficher un menu, lancer un circuit, activer le pilote
automatique, changer de caméra, appuyer sur une touche, capturer l'écran. Par exemple :

```
java -Dtrackfx.script=play:monaco,load,auto,wait:8,shot:monaco,quit -jar target/trackfx.jar
```

## Crédits

- Données cartographiques © OpenStreetMap contributors (ODbL).
- Son moteur : banque d'échantillons du projet FwanTrack, tirée d'un tour embarqué (crédit à la diffusion F1
  d'origine).
- Les temps de référence sont ceux des qualifications réelles (Q3), affichés à titre de comparaison.
- Les bannières des murs portent le logo de Télécom SudParis, marque de l'école, pour ce projet d'étudiants. Le
  fichier vient de « Logo Télécom SudParis.svg » sur Wikipédia. Les autres bannières sont génériques (TRACKFX,
  JAVAFX…).
- La monoplace reprend la livrée de la Red Bull RB22 avec les logos Red Bull, Oracle et Ford. Les images viennent
  de Wikimedia (« RedBullEnergyDrink.svg », « Logo of Red bull.svg », « Oracle logo.svg », « Ford-Logo-Vector.svg »).
  Ce sont des marques déposées, utilisées ici pour un projet personnel, non commercial.
- Textures photographiques : [Poly Haven](https://polyhaven.com), licence CC0 (domaine public) : asphalt_track,
  plastered_wall, old_sandstone_02, clay_roof_tiles_02, concrete_pavement, sparse_grass, rocky_terrain_02, rock_face,
  coast_sand_04.
