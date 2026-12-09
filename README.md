# PartiX — Simulation parallèle de particules

## Présentation générale

Ce projet compare plusieurs façons de paralléliser une simulation de particules tout en conservant le même résultat que le calcul séquentiel. Il sert à montrer le partage du travail entre threads, les conditions de concurrence, la synchronisation par barrières, la protection d’un compteur partagé et les effets du parallélisme sur les performances.

La simulation utilise **2 000 particules**, initialisées avec la graine `42`, et effectue **100 pas de temps**. Chaque particule possède une position `(x, y)`, une vitesse `(vx, vy)` et une accélération `(ax, ay)`. À chaque pas, le programme réalise toujours les deux phases suivantes, dans cet ordre :

1. **Calculer les accélérations** de toutes les particules. Pour calculer l’accélération de la particule `i`, le programme lit la position de chacune des autres particules `j`. Cette phase lit donc l’ensemble des positions.
2. **Mettre à jour les positions et les vitesses** à partir des accélérations calculées. Cette phase écrit les nouvelles positions et vitesses.

Le calcul des accélérations est coûteux : chaque particule examine toutes les autres, soit environ `N × N` interactions par pas (et `100 × N × N` sur la simulation entière). C’est la partie que le programme répartit entre les threads.

### Comment le travail est réparti entre les workers

Un **worker** est un thread qui prend en charge une tranche fixe des indices de particules. Avec `T` threads, le worker `t` traite les indices de l’intervalle `[t × N / T, (t + 1) × N / T)`. Les intervalles ne se chevauchent pas : chaque particule est calculée et mise à jour par un seul worker. En revanche, pour calculer son propre sous-ensemble, chaque worker lit les positions de **toutes** les particules.

Le partage des indices évite que deux workers écrivent les mêmes accélérations, vitesses ou positions. Il ne suffit toutefois pas à garantir l’ordre global des deux phases : sans synchronisation, un worker rapide peut commencer à modifier les positions pendant qu’un autre les lit. Les barrières servent précisément à imposer les frontières entre les phases.

Avec les deux barrières, un pas de simulation fonctionne ainsi :

```text
Tous les workers calculent leurs accélérations
            ↓
Barrière 1 : attendre que tous les calculs soient terminés
            ↓
Tous les workers mettent à jour leurs particules
            ↓
Barrière 2 : attendre que toutes les mises à jour soient terminées
            ↓
Début du pas suivant
```

Le calcul parallèle utilise la même graine et les mêmes formules que la référence séquentielle. Le programme compare ensuite les positions finales avec `ecartMax` : un écart de `0.0` signifie que les deux simulations sont identiques pour les positions comparées. Les exécutions sans barrière montrent au contraire qu’une course de données peut produire un résultat incorrect sans faire planter le programme.

## Les huit parties du projet

Les huit parties ci-dessous suivent le parcours pédagogique, de la référence séquentielle jusqu’à la barrière avec sémaphores. L’ordre de lecture est pédagogique : à l’exécution, `Main` affiche le bonus sémaphore juste après `LockBarrier`, puis les essais du compteur (étape 6) et les mesures (étape 7).

### Partie 1 — Référence séquentielle

**Fichiers :** [`src/Sequentiel.java`](src/Sequentiel.java), [`src/Simulation.java`](src/Simulation.java)

`Sequentiel` exécute les 100 pas avec un seul thread : il calcule les accélérations de toutes les particules, puis met à jour toutes leurs positions. C’est la référence à laquelle les versions parallèles sont comparées.

`Simulation` contient les données et le modèle :

- les tableaux `x`, `y`, `vx`, `vy`, `ax` et `ay` stockent les positions, vitesses et accélérations ;
- le constructeur initialise les positions de manière reproductible grâce à la graine fournie ;
- `computeAccelerations(start, end)` calcule les accélérations des particules de `start` inclus à `end` exclu, en lisant les positions de toutes les particules ;
- `updatePositions(start, end)` met à jour les particules de cette tranche ;
- `ecartMax(autre)` mesure le plus grand écart absolu entre les coordonnées des deux simulations.

La référence fixe l’ordre exact des opérations. Une version parallèle correcte doit obtenir les mêmes positions finales.

### Partie 2 — Parallélisme simple avec création de threads et `join`

**Fichier principal :** [`src/Main.java`](src/Main.java), méthodes `runStep2` et `paralleleSimple`

Pour chaque pas, `paralleleSimple` crée `T` threads. Chaque thread calcule les accélérations d’une tranche différente. Le thread principal appelle ensuite `join()` sur chacun d’eux : il attend donc que tous les calculs d’accélération du pas soient terminés. Il peut alors mettre à jour les positions de toutes les particules sans qu’un calcul d’accélération soit encore en cours.

Cette méthode donne le bon résultat (`écart = 0`) parce que la mise à jour n’a lieu qu’après tous les `join()`. Son inconvénient est le coût de création et de terminaison des threads à chaque pas : pour 100 pas, le programme crée `100 × T` threads.

### Partie 3 — Workers persistants et barrière de moniteur

**Fichiers :** [`src/Worker.java`](src/Worker.java), [`src/Barrier.java`](src/Barrier.java), [`src/MonitorBarrier.java`](src/MonitorBarrier.java), [`src/Main.java`](src/Main.java), méthode `persistant`

Au lieu de recréer les threads à chaque pas, `persistant` crée `T` workers une seule fois. Chaque worker conserve sa tranche et répète les deux phases pendant 100 pas. Les workers partagent une même instance de barrière.

Dans `Worker.run()`, l’ordre est explicite :

1. `computeAccelerations(start, end)` calcule les accélérations de la tranche du worker ;
2. si la première barrière est activée, le worker appelle `barrier.await()` ;
3. `updatePositions(start, end)` met à jour sa tranche ;
4. si la seconde barrière est activée, il appelle de nouveau `barrier.await()` ;
5. le worker passe au pas suivant.

`MonitorBarrier` implémente `await()` avec un moniteur Java (`synchronized`, `wait()` et `notifyAll()`). Elle garde le nombre de workers arrivés (`count`) et le numéro du tour courant (`generation`). Le dernier worker arrivé remet le compteur à zéro, avance la génération et réveille les autres. Les autres attendent dans un `while` tant que leur génération n’a pas changé. Le `while` recontrôle la condition après un réveil ; `notifyAll()` réveille tous les workers qui doivent franchir la barrière.

À la fin, `Main` appelle `join()` sur chaque worker pour attendre la fin complète de la simulation. Les workers persistants évitent les créations répétées et les deux barrières assurent un résultat identique à la référence.

### Partie 4 — Deux scénarios de course de données

**Fichiers :** [`src/Main.java`](src/Main.java), méthode `runStep4`, et [`src/Worker.java`](src/Worker.java)

Cette partie désactive volontairement une barrière à la fois. Elle démontre que les deux frontières de synchronisation ont des rôles différents. Avec quatre workers, les résultats incorrects varient selon l’ordonnancement des threads.

#### Scénario A : désactiver la barrière 1

Le code passe directement du calcul à la mise à jour. Un worker qui termine rapidement son calcul commence à **écrire** les nouvelles positions alors que d’autres workers sont encore en train de **lire** les anciennes positions pour calculer leurs accélérations.

Les accélérations sont alors calculées à partir d’un état mélangé : certaines particules ont déjà leur position du pas suivant et d’autres ont encore celle du pas courant. La simulation diverge de la référence.

#### Scénario B : désactiver la barrière 2

La barrière 1 garantit bien que tous les calculs d’accélération sont terminés avant la mise à jour. Mais sans la seconde barrière, un worker rapide peut commencer le calcul d’accélération du pas suivant pendant que d’autres workers **écrivent encore** les nouvelles positions.

Le calcul du pas suivant lit alors un mélange de positions anciennes et nouvelles. Le résultat diverge également de la référence.

#### Comparaison et interprétation

Avec les deux barrières, tous les workers lisent le même état au calcul des accélérations, puis tous terminent la mise à jour avant le pas suivant : l’écart attendu est `0.0`. Sans barrière, l’erreur n’est pas nécessairement la même à chaque exécution, car le système choisit différemment quand chaque thread s’exécute. Le calcul dépend des positions précédentes ; une petite différence peut donc influencer les pas suivants. C’est un bug silencieux : le programme peut terminer normalement tout en donnant un résultat incorrect.

La commande `run.bat bug` ou `./run.sh bug` lance une démonstration ciblée : les deux scénarios sans barrière, le cas corrigé, puis le compteur sans et avec verrou.

### Partie 5 — Barrière avec `ReentrantLock` et `Condition`

**Fichier :** [`src/LockBarrier.java`](src/LockBarrier.java)

`LockBarrier` applique la même logique de barrière réutilisable que `MonitorBarrier`, mais remplace le moniteur par un `ReentrantLock` et une `Condition` :

- `lock.lock()` protège l’accès au compteur et à la génération ;
- `tourTermine.await()` endort un worker en libérant temporairement le verrou ;
- le dernier worker avance la génération et appelle `signalAll()` pour réveiller les autres ;
- le `while` vérifie que le tour du worker est réellement terminé ;
- le bloc `finally` libère toujours le verrou.

La barrière est réutilisable à chaque appel et à chaque pas. Elle doit être construite avec un nombre de participants égal au nombre de workers qui l’utilisent. Dans le programme, `persistant(4, LockBarrier::new, true, true, ...)` crée quatre workers et une barrière pour quatre participants.

### Partie 6 — Compteur partagé et comptage des rencontres

**Fichiers :** [`src/Compteur.java`](src/Compteur.java), [`src/Main.java`](src/Main.java), méthodes `runStep6_1`, `runStep6_2` et `runStep6_3`, [`src/Worker.java`](src/Worker.java)

Cette partie distingue une mise à jour partagée non protégée d’une mise à jour protégée.

#### Incréments sans verrou

Quatre threads font chacun un million de `compteurNonProtege++`. Le total attendu est donc quatre millions. Mais `++` n’est pas une opération indivisible : il faut lire la valeur, calculer la valeur augmentée, puis l’écrire. Deux threads peuvent lire la même valeur et écrire le même résultat ; l’un des incréments est alors perdu. Le total est généralement inférieur à quatre millions et peut varier d’une exécution à l’autre.

Le champ est `volatile`, mais cela ne rend pas `++` atomique. `volatile` aide à rendre visibles les accès entre threads ; il ne protège pas la séquence complète lecture-modification-écriture.

#### Incréments protégés

`Compteur.ajouter(k)` prend un `ReentrantLock`, modifie `valeur`, puis libère le verrou dans un bloc `finally`. Un seul thread à la fois peut exécuter la modification : les quatre millions d’incréments sont conservés. `valeur()` prend également le verrou afin de lire la valeur de manière cohérente.

#### Comptage des rencontres

Après les 100 pas, chaque worker compte les particules de sa tranche qui ont au moins un voisin à une distance inférieure au seuil. Le résultat local est additionné une seule fois au compteur partagé avec `ajouter(local)`. Ce choix évite de verrouiller le compteur à chaque particule. `Main` compare le total parallèle au total calculé sur la simulation de référence ; les deux valeurs attendues sont `830` avec les paramètres actuels.

### Partie 7 — Mesure des performances

**Fichier :** [`src/Main.java`](src/Main.java), méthode `runStep7`

La mesure utilise les workers persistants et `MonitorBarrier`, avec 2 000 particules et 100 pas. Elle effectue trois essais pour chaque nombre de threads (`1`, `2`, `4`) et conserve le meilleur temps. L’accélération affichée est calculée par `temps avec 1 thread / temps avec T threads`.

Les temps ne sont pas universels : ils dépendent du processeur, du nombre de cœurs, de la JVM, de l’échauffement du JIT et des autres tâches de la machine. Ajouter des threads ne garantit pas une accélération proportionnelle :

- plusieurs threads peuvent partager un même cœur ;
- chaque barrière fait attendre les workers jusqu’au plus lent ;
- la synchronisation a un coût ;
- la création des threads et les autres parties non parallélisées limitent le gain ;
- l’accès aux tableaux et aux caches mémoire peut limiter le débit.

Les valeurs de [`resultats.txt`](resultats.txt) sont un exemple de sortie obtenu sur une machine disposant de deux cœurs. Relancez le programme pour mesurer votre machine ; les écarts des versions correctes et le total des rencontres sont des vérifications fonctionnelles, tandis que les durées sont des mesures variables.

### Partie 8 — Barrière réutilisable avec sémaphores

**Fichiers :** [`src/SemaphoreBarrier.java`](src/SemaphoreBarrier.java), [`src/Barrier.java`](src/Barrier.java)

`SemaphoreBarrier` implémente la même interface `Barrier`, mais s’appuie sur trois sémaphores : `mutex`, `tourniquet1` et `tourniquet2`.

1. **Arrivée :** chaque worker prend `mutex` et incrémente `count`. Le dernier arrivé libère `parties` permis sur `tourniquet1`. Chaque worker prend ensuite un permis à cette première porte ; personne ne la franchit avant que tous soient arrivés.
2. **Sortie :** chaque worker reprend `mutex` et décrémente `count`. Le dernier à sortir libère `parties` permis sur `tourniquet2`. Chaque worker prend ensuite un permis à la seconde porte.

`mutex` protège le compteur partagé. Les deux tourniquets forment une barrière à deux phases : le second empêche un worker déjà rapide de démarrer le tour suivant avant que tous les workers aient atteint la sortie du tour courant. Sans cette seconde phase, les permis et le compteur pourraient se mélanger entre deux passages successifs. Le programme vérifie que cette variante conserve l’écart `0.0`.

## Fichiers du projet

| Fichier | Responsabilité |
|---|---|
| [`src/Simulation.java`](src/Simulation.java) | État, initialisation, calcul des accélérations, déplacement, voisins proches et comparaison des résultats. |
| [`src/Sequentiel.java`](src/Sequentiel.java) | Petit lanceur de la simulation séquentielle de référence. |
| [`src/Worker.java`](src/Worker.java) | Thread persistant : traite une tranche de particules, franchit les barrières et compte éventuellement les rencontres. |
| [`src/Barrier.java`](src/Barrier.java) | Contrat commun `await()` pour les différentes barrières. |
| [`src/MonitorBarrier.java`](src/MonitorBarrier.java) | Barrière utilisant `synchronized`, `wait()` et `notifyAll()`. |
| [`src/LockBarrier.java`](src/LockBarrier.java) | Barrière utilisant `ReentrantLock` et `Condition`. |
| [`src/SemaphoreBarrier.java`](src/SemaphoreBarrier.java) | Barrière à sémaphores avec deux tourniquets. |
| [`src/Compteur.java`](src/Compteur.java) | Compteur partagé protégé par `ReentrantLock`. |
| [`src/Main.java`](src/Main.java) | Lance les étapes, construit les simulations et workers, compare les résultats et mesure les temps. |
| [`src/ParticleGuiApp.java`](src/ParticleGuiApp.java) | Interface graphique de la simulation et visualisation des modes disponibles. |
| [`src/SwingGui.java`](src/SwingGui.java) | Petite interface Swing de visualisation. |
| [`pom.xml`](pom.xml) | Configuration Maven du projet ; les sources Java sont dans `src/`. |
| [`run.bat`](run.bat), [`run.sh`](run.sh) | Compilation directe avec `javac`, puis lancement de `Main`. |
| [`resultats.txt`](resultats.txt) | Exemple de sortie enregistrée ; le lancement ne met pas ce fichier à jour automatiquement. |

## Lancer le programme

Il faut disposer d’un JDK compatible avec Java 21 et exécuter les commandes depuis la racine du projet.

**Windows :**

```bat
run.bat
```

Pour lancer uniquement la démonstration des erreurs de synchronisation et du compteur :

```bat
run.bat bug
```

**Linux ou macOS :**

```sh
./run.sh
```

```sh
./run.sh bug
```

Les scripts compilent les fichiers de `src/` dans `out/`, puis lancent la classe `Main`. L’exécution complète affiche la référence, les versions parallèles, les scénarios avec barrière retirée, les résultats des compteurs, le nombre de rencontres, les mesures et la confirmation de fin des threads.

## Résultats à vérifier

- Versions parallèles avec leurs deux barrières : `écart = 0.0`.
- Version sans la barrière 1 ou sans la barrière 2 : écart généralement non nul et variable.
- Compteur sans verrou : total généralement inférieur à `4 000 000`.
- Compteur avec verrou : total égal à `4 000 000`.
- Rencontres : total parallèle égal à la référence (actuellement `830`).
- Fin de programme : tous les workers ont été attendus par `join()`.
