import java.util.function.BiConsumer;
import java.util.function.IntFunction;

public class Main {
    static final int N = 2000, PAS = 100;
    static final long GRAINE = 42;

    public static void main(String[] args) throws Exception {
        boolean demoBug = args.length > 0 && args[0].equals("bug");

        Simulation ref = runStep1(null);
        if (demoBug) {
            runStep4(ref, null);
            runStep6_1();
            runStep6_2();
            return;
        }
        runStep2(ref, null);
        runStep3(ref, null);
        runStep4(ref, null);
        runStep5(ref, null);
        runBonus(ref, null);
        runStep6_1();
        runStep6_2();
        runStep6_3(ref, null);
        runStep7(null);
        System.out.println("\nFin du programme : tous les threads sont terminés.");
    }

    // ---------- Per-step methods ----------

    public static Simulation runStep1(BiConsumer<Simulation, Integer> onStep) {
        titre("Étape 1 : référence séquentielle");
        Simulation ref = new Simulation(N, GRAINE);
        long t0 = System.nanoTime();
        for (int k = 0; k < PAS; k++) {
            ref.computeAccelerations(0, ref.n);
            ref.updatePositions(0, ref.n);
            if (onStep != null) onStep.accept(ref, k + 1);
        }
        System.out.printf("Temps séquentiel : %.1f ms%n", ms(t0));
        int rencontresRef = 0;
        for (int i = 0; i < ref.n; i++) if (ref.aUnVoisinProche(i)) rencontresRef++;
        System.out.println("Rencontres (référence) : " + rencontresRef);
        afficherQuelquesPositions(ref);
        return ref;
    }

    public static void runStep2(Simulation ref, BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        titre("Étape 2 : version parallèle simple (threads à chaque pas + join)");
        for (int T : new int[]{2, 4}) {
            Simulation s = new Simulation(N, GRAINE);
            long t0 = System.nanoTime();
            paralleleSimple(s, T, onStep);
            System.out.printf("T=%d  écart=%s  temps=%.1f ms%n", T, s.ecartMax(ref), ms(t0));
        }
    }

    public static void runStep3(Simulation ref, BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        titre("Étape 3 : threads persistants + MonitorBarrier (3 exécutions, T=4)");
        for (int r = 1; r <= 3; r++) {
            long t0 = System.nanoTime();
            Simulation s = persistant(4, MonitorBarrier::new, true, true, null, onStep);
            System.out.printf("Exécution %d : écart=%s  temps=%.1f ms%n", r, s.ecartMax(ref), ms(t0));
        }
    }

    public static void runStep4(Simulation ref, BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        titre("Étape 4 : bug sans barrière (T=4, 3 exécutions chacune)");
        System.out.println("-- Sans la barrière 1 (on déplace pendant que d'autres lisent) :");
        for (int r = 1; r <= 3; r++) {
            BiConsumer<Simulation, Integer> cb = (r == 1) ? onStep : null;
            Simulation s = persistant(4, MonitorBarrier::new, false, true, null, cb);
            System.out.println("   écart=" + s.ecartMax(ref));
        }
        System.out.println("-- Sans la barrière 2 (on lit pendant que d'autres écrivent) :");
        for (int r = 1; r <= 3; r++) {
            Simulation s = persistant(4, MonitorBarrier::new, true, false, null, null);
            System.out.println("   écart=" + s.ecartMax(ref));
        }
        System.out.println("-- Avec les deux barrières (correction) :");
        for (int r = 1; r <= 3; r++) {
            Simulation s = persistant(4, MonitorBarrier::new, true, true, null, null);
            System.out.println("   écart=" + s.ecartMax(ref));
        }
    }

    public static void runStep5(Simulation ref, BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        titre("Étape 5 : barrière ReentrantLock + Condition (3 exécutions, T=4)");
        for (int r = 1; r <= 3; r++) {
            long t0 = System.nanoTime();
            Simulation s = persistant(4, LockBarrier::new, true, true, null, onStep);
            System.out.printf("Exécution %d : écart=%s  temps=%.1f ms%n", r, s.ecartMax(ref), ms(t0));
        }
    }

    public static void runBonus(Simulation ref, BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        titre("Bonus : barrière avec sémaphores (3 exécutions, T=4)");
        for (int r = 1; r <= 3; r++) {
            long t0 = System.nanoTime();
            Simulation s = persistant(4, SemaphoreBarrier::new, true, true, null, onStep);
            System.out.printf("Exécution %d : écart=%s  temps=%.1f ms%n", r, s.ecartMax(ref), ms(t0));
        }
    }

    public static void runStep6_1() throws InterruptedException {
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

    public static void runStep6_2() throws InterruptedException {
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

    public static void runStep6_3(Simulation ref, BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        titre("Étape 6.3 : rencontres comptées par les Workers (T=4)");
        Compteur rencontres = new Compteur();
        Simulation s = persistant(4, MonitorBarrier::new, true, true, rencontres, onStep);
        int refCount = 0;
        for (int i = 0; i < ref.n; i++) if (ref.aUnVoisinProche(i)) refCount++;
        System.out.println("Rencontres (parallèle) : " + rencontres.valeur()
                + "   référence : " + refCount + "   écart positions=" + s.ecartMax(ref));
    }

    public static void runStep7(BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        titre("Étape 7 : mesures (MonitorBarrier, N=2000, 100 pas, meilleur de 3)");
        System.out.println("Cœurs disponibles : " + Runtime.getRuntime().availableProcessors());
        persistant(4, MonitorBarrier::new, true, true, null);
        double t1 = 0;
        System.out.println("Threads | Temps (ms) | Accélération");
        for (int T : new int[]{1, 2, 4}) {
            double best = Double.MAX_VALUE;
            for (int r = 0; r < 3; r++) {
                long d = System.nanoTime();
                persistant(T, MonitorBarrier::new, true, true, null);
                best = Math.min(best, ms(d));
            }
            if (T == 1) t1 = best;
            System.out.printf("   %d    | %9.1f  | %.2f%n", T, best, t1 / best);
        }
        if (onStep != null) {
            // Visual demo only, no timing printed.
            persistant(4, MonitorBarrier::new, true, true, null, onStep);
        }
    }

    // ---------- Helpers ----------

    static void paralleleSimple(Simulation sim, int T) throws InterruptedException {
        paralleleSimple(sim, T, null);
    }

    static void paralleleSimple(Simulation sim, int T, BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        for (int k = 0; k < PAS; k++) {
            Thread[] th = new Thread[T];
            for (int t = 0; t < T; t++) {
                final int start = t * sim.n / T, end = (t + 1) * sim.n / T;
                th[t] = new Thread(() -> sim.computeAccelerations(start, end));
                th[t].start();
            }
            for (Thread t : th) t.join();
            sim.updatePositions(0, sim.n);
            if (onStep != null) onStep.accept(sim, k + 1);
        }
    }

    static Simulation persistant(int T, IntFunction<Barrier> fabrique, boolean b1, boolean b2, Compteur r) throws InterruptedException {
        return persistant(T, fabrique, b1, b2, r, null);
    }

    static Simulation persistant(int T, IntFunction<Barrier> fabrique, boolean b1, boolean b2,
                                 Compteur r, BiConsumer<Simulation, Integer> onStep) throws InterruptedException {
        Simulation sim = new Simulation(N, GRAINE);
        Barrier barrier = fabrique.apply(T);
        Worker[] w = new Worker[T];
        for (int t = 0; t < T; t++) {
            w[t] = new Worker(sim, t * sim.n / T, (t + 1) * sim.n / T, PAS, barrier, b1, b2, r);
            if (onStep != null && t == 0) w[t].setOnStep(onStep);
            w[t].start();
        }
        for (Worker x : w) x.join();
        return sim;
    }

    static void etape4(Simulation ref) throws InterruptedException { runStep4(ref, null); }
    static void etape6Probleme() throws InterruptedException { runStep6_1(); }
    static void etape6Correction() throws InterruptedException { runStep6_2(); }

    static volatile int compteurNonProtege = 0;

    static void afficherQuelquesPositions(Simulation s) {
        System.out.println("Positions finales (5 premières particules) :");
        for (int i = 0; i < 5; i++) System.out.printf("  p%d : (%.6f, %.6f)%n", i, s.x[i], s.y[i]);
    }
    static double ms(long t0) { return (System.nanoTime() - t0) / 1e6; }
    static void titre(String t) { System.out.println("\n=== " + t + " ==="); }
}