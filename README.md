# ⛏️ Survie en ligne — Serveur Minecraft Java Edition codé en pur Java 21

![Java](https://img.shields.io/badge/Java-21%20LTS-orange?style=for-the-badge&logo=openjdk)
![Minecraft](https://img.shields.io/badge/Minecraft-1.20.4%20(Protocole%20765)-3fb950?style=for-the-badge)
![Dependencies](https://img.shields.io/badge/D%C3%A9pendances-0%20externe-58a6ff?style=for-the-badge)
![License](https://img.shields.io/badge/Licence-MIT-lightgrey?style=for-the-badge)

**Survie en ligne** est un serveur Minecraft Java Edition (version **1.20.4 / protocole 765**) développé **intégralement from scratch en pur Java 21**, sans aucune bibliothèque tierce (ni Netty, ni Gson, ni Guava, ni Paper/Spigot).

Ce projet met en œuvre une architecture réseau et moteur de jeu complète : encodage binaire bas niveau (`VarInt`, `NBT`, compression `Zlib`), concurrence moderne via les **Virtual Threads** de Java 21, génération procédurale de monde survie (bruit de Perlin multi-octaves), boucle de simulation cadencée à **20 TPS**, persistance compressée sur disque et **dashboard web d'administration temps réel** intégré.

---

## ✨ Fonctionnalités principales

### 🌐 Réseau & Protocole Minecraft 1.20.4 (Protocole 765)
- **Machine à états complète** : `HANDSHAKING` → `STATUS` (Server List Ping) et `LOGIN` → `CONFIGURATION` → `PLAY`.
- **Server List Ping (SLP)** : le serveur apparaît nativement dans la liste multijoueur Minecraft avec MOTD coloré, compteur de joueurs et mesure de latence.
- **Virtual Threads (Java 21)** : chaque client TCP est géré de façon légère sur son propre Virtual Thread (`Executors.newVirtualThreadPerTaskExecutor()`).
- **Encodage binaire maison** : `VarInt`, `VarLong`, positions 64-bit, chaînes UTF-8, `BitSet`, sérialiseur **NBT** typé (`sealed interface` + `record`) et compression **Zlib** configurable.
- **Registres 1.20.4 complets** : génération NBT des registres `dimension_type`, `worldgen/biome`, `chat_type` et des 44 `damage_type` vanilla.

### 🌍 Moteur de monde Survie & Persistance
- **Génération procédurale (`SURVIVAL`)** : bruit de Perlin 2D multi-octaves déterministe (graine configurable) générant collines, vallées, lacs, plages de sable, couche de bedrock et arbres en chêne. Mode monde plat (`FLAT`) également disponible.
- **Encodage de chunks 1.20.4** : sections 16×16×16 avec palettes dynamiques bit-packées, calcul automatique des heightmaps `MOTION_BLOCKING` et éclairage du ciel.
- **Interactions multijoueur temps réel** : déplacements synchronisés, liste des joueurs (Tab), chat global, pose et cassage de blocs diffusés à tous les joueurs.
- **Cycle jour/nuit & persistance GZIP** : sauvegarde automatique et manuelle (`/save`) des chunks modifiés au format binaire compressé `.vchunk`.

### 📊 Dashboard Web d'Administration intégré (`http://localhost:8080`)
- Serveur HTTP léger intégré (API standard `com.sun.net.httpserver`, zéro dépendance).
- **Métriques temps réel** : TPS, MSPT, graphique historique sur 60 secondes, utilisation mémoire JVM, nombre de chunks chargés et débit de paquets.
- **Carte 2D interactive (Canvas)** : aperçu en direct d'une zone de 96×96 blocs autour du spawn (herbe, arbres, sable, eau, constructions) avec la position live des joueurs.
- **Gestion des joueurs & console live** : tableau des joueurs connectés (position, mode de jeu, ping, bouton *Kick*), flux de logs coloré et terminal pour exécuter n'importe quelle commande serveur depuis le navigateur.

---

## 🏗️ Architecture technique

```mermaid
flowchart LR
    MC["Client Minecraft 1.20.4"] <-->|"TCP :25565 (VarInt / Zlib / NBT)"| NET["NetworkServer (Virtual Threads)"]
    NET --> CONN["ClientConnection (Machine à états)"]
    CONN <--> CORE["MinecraftServer (Boucle 20 TPS)"]
    CORE --> WORLD["World & WorldGenerator (Perlin 2D + Chunks)"]
    WORLD --> DISK["ChunkStorage (.vchunk GZIP)"]
    CORE --> CMD["CommandManager (/tp, /time, /gamemode...)"]
    CORE --> METRICS["ServerMetrics & ServerLogger"]
    WEB["WebDashboardServer (HTTP :8080)"] --> CORE
    BROWSER["Navigateur Admin"] <-->|"HTML / Canvas / API JSON"| WEB
```

---

## 🚀 Démarrage rapide

### Prérequis
- **Java 21 LTS** (ou supérieur). Aucun outil externe requis (`./survie.sh` compile et exécute directement avec `javac`/`java`, et un `pom.xml` est fourni pour Maven / IntelliJ / VS Code).

### Lancer le serveur
```bash
git clone <url-de-votre-depot>
cd survie-en-ligne
chmod +x survie.sh
./survie.sh run
```

Une fois démarré :
1. **En jeu (Minecraft Java Edition 1.20.4)** : Multijoueur → Connexion directe → `localhost:25565`.
2. **Dashboard web d'administration** : ouvrez **[http://localhost:8080](http://localhost:8080)** dans votre navigateur.

### Exécuter la suite de tests (unitaires + intégration TCP + API web)
```bash
./survie.sh test
```

### Lancer le benchmark multijoueur intégré (bots simulés)
```bash
./survie.sh benchmark 25 3
```

---

## 🎮 Commandes disponibles (jeu, console & dashboard web)

| Commande | Description |
| :--- | :--- |
| `/help` | Affiche la liste des commandes disponibles |
| `/list` | Liste les joueurs connectés avec leur latence (ms) |
| `/say <message>` | Diffuse une annonce serveur dans le chat |
| `/tp [joueur] <x> <y> <z>` | Téléporte un joueur aux coordonnées indiquées |
| `/spawn` | Téléporte au point d'apparition du monde |
| `/gamemode <survival\|creative\|adventure\|spectator> [joueur]` | Change le mode de jeu d'un joueur |
| `/time <day\|noon\|sunset\|night\|set <ticks>>` | Modifie l'heure du cycle jour/nuit |
| `/tps` | Affiche les TPS, MSPT, mémoire JVM et chunks chargés |
| `/seed` | Affiche la graine et le type du monde |
| `/save` | Force la sauvegarde des chunks modifiés sur disque |
| `/kick <joueur> [raison]` | Expulse un joueur du serveur |
| `/stop` | Sauvegarde le monde et arrête proprement le serveur |

---

## ⚙️ Configuration (`server.properties`)

Le fichier `server.properties` est généré automatiquement au premier lancement :

| Propriété | Défaut | Description |
| :--- | :--- | :--- |
| `server-port` | `25565` | Port TCP d'écoute du serveur Minecraft |
| `motd` | `§aSurvie en ligne \| ...` | Message affiché dans la liste des serveurs |
| `max-players` | `20` | Nombre maximum de joueurs simultanés |
| `view-distance` | `4` | Rayon de chunks envoyés autour de chaque joueur |
| `world-type` | `SURVIVAL` | `SURVIVAL` (relief Perlin + arbres) ou `FLAT` |
| `world-seed` | `421337` | Graine de génération du monde |
| `gamemode` | `SURVIVAL` | Mode de jeu par défaut (`SURVIVAL`, `CREATIVE`, etc.) |
| `web-dashboard-enabled` | `true` | Active/désactive le dashboard web d'administration |
| `web-dashboard-port` | `8080` | Port HTTP du dashboard web |
| `network-compression-threshold` | `-1` | Seuil de compression Zlib en octets (`-1` = désactivé) |
| `autosave-interval-seconds` | `120` | Intervalle de sauvegarde automatique des chunks modifiés |

---

## 📈 Benchmarks mesurés

Résultats obtenus via `./survie.sh benchmark 25 3` (25 clients Minecraft 1.20.4 réels connectés simultanément, échangeant des chunks et des déplacements en continu sur Java 21) :

| Métrique | Valeur mesurée |
| :--- | :--- |
| Joueurs simultanés connectés | **25 / 25** (en **48 ms**) |
| Chunks encodés et streamés | **625 chunks** |
| Paquets traités en 3 secondes | **21 875 paquets** |
| Stabilité de la boucle serveur | **20.00 TPS** constants |
| Temps moyen par tick (MSPT) | **0.09 ms** (budget : 50 ms) |

---

## 📂 Structure du projet

```text
survie-en-ligne/
├── .github/workflows/ci.yml       # Pipeline GitHub Actions (build, tests & benchmark sur Java 21)
├── pom.xml                        # Descripteur Maven standard (IDE & CI)
├── survie.sh                      # Script autonome : build, test, run, benchmark, clean
├── src/
│   ├── main/
│   │   ├── java/fr/survieenligne/
│   │   │   ├── Main.java          # Point d'entrée CLI (serveur & mode benchmark)
│   │   │   ├── command/           # Registre et exécution des commandes
│   │   │   ├── config/            # Chargement et génération de server.properties
│   │   │   ├── entity/            # Modèles Player, Location, GameMode
│   │   │   ├── logging/           # Logger ANSI + historique circulaire en mémoire
│   │   │   ├── network/           # Serveur TCP (Virtual Threads) & machine à états 1.20.4
│   │   │   ├── protocol/          # Constantes 765, PacketBuffer, PacketFramer, NBT, Registries
│   │   │   ├── server/            # Boucle 20 TPS, métriques TPS/MSPT, synchronisation joueurs
│   │   │   ├── tools/             # LoadTestClient (bots de stress-test protocole réel)
│   │   │   ├── web/               # Dashboard web HTTP + API JSON + carte 2D
│   │   │   └── world/             # PerlinNoise, WorldGenerator, Chunk bit-packed, ChunkStorage GZIP
│   │   └── resources/web/
│   │       └── dashboard.html     # Interface d'administration temps réel (dark mode, Canvas 2D)
│   └── test/java/fr/survieenligne/
│       └── SurvieServerTestSuite.java # 8 tests unitaires & d'intégration réseau End-to-End
└── LICENSE                        # Licence MIT
```

---

## 📄 Licence

Distribué sous licence **MIT**. Voir le fichier [LICENSE](LICENSE) pour plus d'informations.
