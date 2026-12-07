# Projet de programmation parallèle et concurrente — Simulation de particules

Binôme : ______________________ / ______________________

## Organisation du code (`src/`)

| Fichier | Rôle |
|---|---|
| `Simulation.java`, `Sequentiel.java` | Code fourni (non modifié) |
| `Barrier.java` | Interface `await()` |
| `MonitorBarrier.java` | Étape 3 : barrière `synchronized / wait / notifyAll` |
| `LockBarrier.java` | Étape 5 : barrière `ReentrantLock + Condition` |
| `SemaphoreBarrier.java` | Bonus : barrière à sémaphores (double tourniquet) |
| `Worker.java` | Thread persistant : 2 phases × 100 pas, puis comptage des rencontres |
| `Compteur.java` | Étape 6 : compteur protégé par `ReentrantLock` |
| `Main.java` | Lance toutes les étapes, affiche l'écart avec la référence et les temps |

Lancement : `./run.sh` (Linux/macOS) ou `run.bat` (Windows). Démo de soutenance (bugs + corrections uniquement) : `./run.sh bug`.
Sortie complète d'une exécution : `resultats.txt`.

## Résultats obtenus

| Vérification | Critère | Obtenu |
|---|---|---|
| Étape 2 (T = 2 et 4) | écart = 0 | 0.0 |
| Étape 3 MonitorBarrier, 3 exécutions | écart = 0 à chaque fois | 0.0 / 0.0 / 0.0 |
| Étape 4 sans barrière 1 | écart ≠ 0 | ≈ 2.0, varie à chaque exécution |
| Étape 4 sans barrière 2 | écart ≠ 0 | ≈ 0.9, varie à chaque exécution |
| Étape 5 LockBarrier | écart = 0 | 0.0 / 0.0 / 0.0 |
| Bonus SemaphoreBarrier | écart = 0 | 0.0 / 0.0 / 0.0 |
| Compteur sans verrou | < 4 000 000 | 3 200 634 / 1 956 250 / 1 514 333 |
| Compteur avec verrou | = 4 000 000 | 4 000 000 (×3) |
| Rencontres | = référence | 830 (référence : 830) |
| Fin du programme | aucun thread bloqué | OK |

## Réponses aux questions

### Étape 2 — Pourquoi attendre tous les threads avant `updatePositions` ?
`computeAccelerations` **lit les positions de toutes les particules**. Si le main déplaçait les particules alors qu'un thread calcule encore, ce thread lirait un mélange d'anciennes et de nouvelles positions : les accélérations seraient fausses (condition de concurrence). Le `join()` garantit que toutes les accélérations du pas `k` ont été calculées avec les positions du pas `k`, comme dans la version séquentielle. Il garantit aussi la visibilité mémoire : tout ce qu'un thread a écrit (`ax`, `ay`) est visible par le main après `join()` (relation *happens-before*).

### Étape 3 — Pourquoi `while` et non `if` autour de `wait()` ?
1. **Réveils parasites** (*spurious wakeups*) : la JVM autorise un thread à sortir de `wait()` sans notification.
2. Être réveillé ne veut pas dire que la condition est vraie : on doit **la revérifier** après avoir repris le verrou.
3. La barrière sert 200 fois : on ne repart que si **notre** tour (`generation`) est terminé. On compare au numéro de tour mémorisé à l'arrivée (et non `count < parties`, car `count` est remis à 0 par le dernier, et un thread rapide peut déjà être revenu l'incrémenter pour le tour suivant).

### Étape 3 — Pourquoi `notifyAll()` et non `notify()` ?
Quand le dernier thread arrive, **les T−1 autres** doivent repartir. `notify()` n'en réveillerait qu'**un seul** (choisi arbitrairement) : les autres resteraient bloqués dans `wait()` pour toujours → **interblocage**, le programme ne se termine jamais.

### Étape 4 — Observations sans barrière
Résultats (T = 4) : sans la barrière 1, écart ≈ 2.08 / 2.04 / 1.98 ; sans la barrière 2, écart ≈ 0.91 / 0.93 / 0.95. Les valeurs **changent à chaque exécution**. Avec les deux barrières : 0.0 à chaque fois. Le programme ne plante pas : le bug est silencieux.

- **Sans barrière 1** : un thread rapide termine son calcul et **déplace ses particules** alors que les autres threads sont encore en train de **lire** ces positions pour calculer leurs accélérations. Ils calculent donc avec des positions à moitié mises à jour.
- **Sans barrière 2** : un thread rapide passe au pas suivant et **lit** toutes les positions pendant que d'autres threads sont encore en train de les **écrire** (`updatePositions`). Il mélange des positions du pas `k` et du pas `k+1`.
- **Pourquoi c'est différent à chaque fois** : l'ordonnancement des threads par le système n'est pas déterministe ; l'erreur dépend de quel thread avance plus vite à quel moment. Comme la gravitation est un système chaotique, une petite erreur au début s'amplifie au fil des 100 pas.

### Étape 6 — Pourquoi `compteur++` n'est-il pas sûr ?
`compteur++` n'est **pas atomique** : c'est trois opérations — **lire** la valeur, **ajouter 1**, **réécrire**. Deux threads peuvent lire la même valeur (ex. 10), calculer 11 chacun et écrire 11 : un incrément est **perdu**. D'où des totaux < 4 000 000 qui varient d'une exécution à l'autre.
Avec `Compteur.ajouter()`, le `ReentrantLock` garantit l'**exclusion mutuelle** : la séquence lire-modifier-écrire s'exécute entière par un seul thread à la fois → 4 000 000 exactement. Le `unlock()` est dans un `finally` pour toujours libérer le verrou.

Remarque : le champ est déclaré `volatile`. Sans cela, le compilateur JIT peut optimiser la boucle (garder la valeur dans un registre et n'écrire qu'à la fin), ce qui rend le bug intermittent (on a obtenu parfois 4 000 000 par chance). `volatile` force chaque accès en mémoire mais **ne rend pas `++` atomique** : le bug reste.

Pour les rencontres, chaque Worker compte dans une **variable locale** (aucun partage, aucun verrou nécessaire) puis appelle `ajouter` **une seule fois** : 4 prises de verrou au lieu de 2 000, donc presque aucune contention.

## Étape 7 — Mesures

Version de l'étape 3 (MonitorBarrier), N = 2 000, 100 pas, meilleur de 3 exécutions. Machine de test : **2 cœurs**.

| Threads | Temps (ms) | Accélération |
|---|---|---|
| 1 | 1086.7 | 1.00 |
| 2 | 589.6 | 1.84 |
| 4 | 665.8 | 1.63 |

> ⚠️ Refaites la mesure sur votre machine (`./run.sh`) et remplacez ces valeurs : avec 4 cœurs ou plus, T = 4 doit être nettement plus rapide que T = 2.

### Pourquoi l'accélération n'atteint-elle pas exactement T ?
- **Nombre de cœurs** : sur notre machine il n'y a que 2 cœurs ; avec 4 threads, ils se partagent les cœurs → pas de gain, voire une perte (changements de contexte).
- **Attente aux barrières** : à chaque barrière, tout le monde attend le plus lent. 200 barrières par simulation, avec des threads plus ou moins ralentis par le système.
- **Coût de la synchronisation** : prise du verrou du moniteur, `wait`/`notifyAll`, réveil des threads.
- **Partie séquentielle / création des threads** (loi d'Amdahl) : création et `join` des threads, initialisation.
- **Mémoire et caches** : tous les threads lisent les mêmes tableaux `x`, `y` ; l'écriture de `ax`, `ay` voisins peut provoquer du faux partage de lignes de cache.
- **Autres processus** de la machine et JIT de la JVM.

### Étape 2 vs étape 3
L'étape 2 crée 100 × T threads ; l'étape 3 n'en crée que T et parallélise aussi `updatePositions`. Sur nos mesures, T = 4 : ≈ 795 ms (étape 2) contre ≈ 680 ms (étape 3).

## Bonus — Barrière avec sémaphores
`SemaphoreBarrier` utilise un `mutex` (sémaphore à 1 permis) pour protéger le compteur et **deux tourniquets** :
1. Le dernier arrivé libère `parties` permis sur `tourniquet1` → tout le monde passe.
2. Ensuite chacun décrémente `count` ; le dernier sorti libère `tourniquet2`.

Le second tourniquet rend la barrière **réutilisable** : sans lui, un thread rapide pourrait reprendre un permis du tour suivant avant que les autres soient sortis. Résultat : écart = 0 à chaque exécution.

## Plan de soutenance (10 min)
1. (1 min) Le problème : 2 phases par pas, lecture de toutes les positions.
2. (2 min) Étape 2 → étape 3 : threads persistants et `MonitorBarrier` (montrer `while` + `generation` + `notifyAll`).
3. (3 min) **Démo bug** : `./run.sh bug` → écarts ≠ 0 qui changent, puis 0.0 avec les deux barrières ; compteur < 4 000 000 puis 4 000 000 avec le verrou.
4. (2 min) `LockBarrier` et `SemaphoreBarrier`.
5. (2 min) Tableau des mesures et explication de l'accélération.
