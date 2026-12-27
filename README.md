# Voronoi World (Forge 1.20.1)

## Obtenir le .jar
**Sur ton PC** : installe le JDK 17 et Gradle 8.8, puis lance `gradle build` dans ce dossier.
Le mod est dans `build/libs/`. La première compilation télécharge Minecraft et dure plusieurs minutes.

**Sans rien installer** : mets le contenu du dossier (y compris `.github`) dans un dépôt GitHub,
onglet Actions, puis télécharge l'artefact `voronoiworld-jar`.

En cas d'erreur de compilation, envoie le message complet : la couche Forge n'a pas encore été compilée.

## Utiliser
- Solo : Créer un monde > onglet Monde > Type de monde : **Monde Voronoi**.
- Serveur : `level-type=voronoiworld\:voronoi` dans `server.properties`.
- Seulement dans un **nouveau** monde.
- F3 affiche le type de cellule et la distance à la frontière.
- Biomes O' Plenty est facultatif ; installe-le avec ses dépendances (TerraBlender).

## Réglages
`src/main/resources/data/voronoiworld/worldgen/world_preset/voronoi.json` (modifiable aussi par datapack) :
- `cell_size` : espacement des cellules, 1600 minimum (garantit au moins 1000 blocs de large).
- `biomes` : liste par emplacement. Un identifiant absent est ignoré et signalé dans `latest.log`.

## Limites de cette version
- Pas de biomes souterrains (grottes luxuriantes, deep dark), donc pas de cités antiques.
- Grottes et surfaces propres au mod : les carvers vanilla et les règles de surface de BoP ne s'appliquent pas.
- À éviter avec un autre mod qui remplace la génération de l'Overworld.

## Tester le terrain sans Minecraft
    javac -encoding utf-8 -d out src/main/java/fr/voronoiworld/core/*.java tools/Preview.java
    mkdir apercus && java -cp out Preview apercus
