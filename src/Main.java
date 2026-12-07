import java.util.function.IntFunction;

// Lance toutes les versions du projet et affiche écart avec la référence + temps.
// Usage : java Main            -> tout le projet
//         java Main bug        -> uniquement la démo des bugs (étapes 4 et 6) pour la soutenance
public class Main {
    static final int N = 2000, PAS = 100;
    static final long GRAINE = 42;

    public static void main(String[] args) throws Exception {
        boolean demoBug = args.length > 0 && args[0].equals("bug");

        // ===== Étape 1 : référence séquentielle =====
        titre("Étape 1 : référence séquentielle");
        Simulation ref = new Simulation(N, GRAINE);
        long t0 = System.nanoTime();
        for (int k = 0; k < PAS; k++) {
            ref.computeAccelerations(0, ref.n);
            ref.updatePositions(0, ref.n);
        }
        System.out.printf("Temps séquentiel : %.1f ms%n", ms(t0));
        int rencontresRef = 0;
        for (int i = 0; i < ref.n; i++) if (ref.aUnVoisinProche(i)) rencontresRef++;
        System.out.println("Rencontres (référence) : " + rencontresRef);
        afficherQuelquesPositions(ref);

        if (demoBug) { etape4(ref); etape6Probleme(); etape6Correction(); return; }

        // ===== Étape 2 : threads créés à chaque pas + join =====
        titre("Étape 2 : version parallèle simple (threads à chaque pas + join)");
        for (int T : new int[]{2, 4}) {
            Simulation s = new Simulation(N, GRAINE);
            t0 = System.nanoTime();
            paralleleSimple(s, T);
            System.out.printf("T=%d  écart=%s  temps=%.1f ms%n", T, s.ecartMax(ref), ms(t0));
        }

        // ===== Étape 3 : threads persistants + MonitorBarrier =====
        titre("Étape 3 : threads persistants + MonitorBarrier (3 exécutions, T=4)");
        for (int r = 1; r <= 3; r++) {
            t0 = System.nanoTime();
            Simulation s = persistant(4, MonitorBarrier::new, true, true, null);
            System.out.printf("Exécution %d : écart=%s  temps=%.1f ms%n", r, s.ecartMax(ref), ms(t0));
        }

        // ===== Étape 4 : bug sans barrière =====
        etape4(ref);

        // ===== Étape 5 : LockBarrier =====
        titre("Étape 5 : barrière ReentrantLock + Condition (3 exécutions, T=4)");
        for (int r = 1; r <= 3; r++) {
            t0 = System.nanoTime();
            Simulation s = persistant(4, LockBarrier::new, true, true, null);
            System.out.printf("Exécution %d : écart=%s  temps=%.1f ms%n", r, s.ecartMax(ref), ms(t0));
        }

        // ===== Bonus : SemaphoreBarrier =====
        titre("Bonus : barrière avec sémaphores (3 exécutions, T=4)");
        for (int r = 1; r <= 3; r++) {
            t0 = System.nanoTime();
            Simulation s = persistant(4, SemaphoreBarrier::new, true, true, null);
            System.out.printf("Exécution %d : écart=%s  temps=%.1f ms%n", r, s.ecartMax(ref), ms(t0));
        }

        // ===== Étape 6 : compteur =====
        etape6Probleme();
        etape6Correction();
        titre("Étape 6.3 : rencontres comptées par les Workers (T=4)");
        Compteur rencontres = new Compteur();
        Simulation s6 = persistant(4, MonitorBarrier::new, true, true, rencontres);
        System.out.println("Rencontres (parallèle) : " + rencontres.valeur()
                + "   référence : " + rencontresRef + "   écart positions=" + s6.ecartMax(ref));

        // ===== Étape 7 : mesures =====
        titre("Étape 7 : mesures (MonitorBarrier, N=2000, 100 pas, meilleur de 3)");
        System.out.println("Cœurs disponibles : " + Runtime.getRuntime().availableProcessors());
        persistant(4, MonitorBarrier::new, true, true, null); // échauffement JIT
        double t1 = 0;
        System.out.println("Threads | Temps (ms) | Accélération");
        for (int T : new int[]{1, 2, 4}) {
            double best = Double.MAX_VALUE;
            for (int r = 0; r < 3; r++) {
                long d = System.nanoTime();
                Simulation s = persistant(T, MonitorBarrier::new, true, true, null);
                best = Math.min(best, ms(d));
                if (s.ecartMax(ref) != 0) System.out.println("  ATTENTION écart non nul !");
            }
            if (T == 1) t1 = best;
            System.out.printf("   %d    | %9.1f  | %.2f%n", T, best, t1 / best);
        }
        System.out.println("\nFin du programme : tous les threads sont terminés.");
    }

    // Étape 2
    static void paralleleSimple(Simulation sim, int T) throws InterruptedException {
        for (int k = 0; k < PAS; k++) {
            Thread[] th = new Thread[T];
            for (int t = 0; t < T; t++) {
                final int start = t * sim.n / T, end = (t + 1) * sim.n / T;
                th[t] = new Thread(() -> sim.computeAccelerations(start, end));
                th[t].start();
            }
            for (Thread t : th) t.join();      // rendez-vous : tout le monde a fini de LIRE
            sim.updatePositions(0, sim.n);     // le main déplace toutes les particules
        }
    }

    // Étapes 3 à 7 : T Workers persistants partageant une barrière
    static Simulation persistant(int T, IntFunction<Barrier> fabrique, boolean b1, boolean b2,
                                 Compteur rencontres) throws InterruptedException {
        Simulation sim = new Simulation(N, GRAINE);
        Barrier barrier = fabrique.apply(T);
        Worker[] w = new Worker[T];
        for (int t = 0; t < T; t++) {
            w[t] = new Worker(sim, t * sim.n / T, (t + 1) * sim.n / T, PAS, barrier, b1, b2, rencontres);
            w[t].start();
        }
        for (Worker x : w) x.join();
        return sim;
    }

    static void etape4(Simulation ref) throws InterruptedException {
        titre("Étape 4 : bug sans barrière (T=4, 3 exécutions chacune)");
        System.out.println("-- Sans la barrière 1 (on déplace pendant que d'autres lisent) :");
        for (int r = 1; r <= 3; r++)
            System.out.println("   écart=" + persistant(4, MonitorBarrier::new, false, true, null).ecartMax(ref));
        System.out.println("-- Sans la barrière 2 (on lit pendant que d'autres écrivent) :");
        for (int r = 1; r <= 3; r++)
            System.out.println("   écart=" + persistant(4, MonitorBarrier::new, true, false, null).ecartMax(ref));
        System.out.println("-- Avec les deux barrières (correction) :");
        for (int r = 1; r <= 3; r++)
            System.out.println("   écart=" + persistant(4, MonitorBarrier::new, true, true, null).ecartMax(ref));
    }

    // Étape 6.1 : compteur++ non protégé
    // volatile : force chaque ++ à passer par la mémoire (sinon le JIT peut regrouper
    // la boucle en un seul ajout et masquer le bug). compteur++ reste NON atomique.
    static volatile int compteurNonProtege = 0;
    static void etape6Probleme() throws InterruptedException {
        titre("Étape 6.1 : compteur++ SANS verrou (attendu 4 000 000)");
        for (int r = 1; r <= 3; r++) {
            compteurNonProtege = 0;
            Thread[] th = new Thread[4];
            for (int t = 0; t < 4; t++) {
                th[t] = new Thread(() -> { for (int i = 0; i < 1_000_000; i++) compteurNonProtege++; });
                th[t].start();
            }
            for (Thread t : th) t.join();
            System.out.println("Exécution " + r + " : total = " + compteurNonProtege);
        }
    }

    // Étape 6.2 : Compteur avec ReentrantLock
    static void etape6Correction() throws InterruptedException {
        titre("Étape 6.2 : Compteur AVEC ReentrantLock (attendu 4 000 000)");
        for (int r = 1; r <= 3; r++) {
            Compteur c = new Compteur();
            Thread[] th = new Thread[4];
            for (int t = 0; t < 4; t++) {
                th[t] = new Thread(() -> { for (int i = 0; i < 1_000_000; i++) c.ajouter(1); });
                th[t].start();
            }
            for (Thread t : th) t.join();
            System.out.println("Exécution " + r + " : total = " + c.valeur());
        }
    }

    static void afficherQuelquesPositions(Simulation s) {
        System.out.println("Positions finales (5 premières particules) :");
        for (int i = 0; i < 5; i++) System.out.printf("  p%d : (%.6f, %.6f)%n", i, s.x[i], s.y[i]);
    }
    static double ms(long t0) { return (System.nanoTime() - t0) / 1e6; }
    static void titre(String t) { System.out.println("\n=== " + t + " ==="); }
}
