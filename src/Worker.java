// Étapes 3 à 7 : thread persistant qui fait lui-même les deux phases sur son bloc
public class Worker extends Thread {
    private final Simulation sim;
    private final int start, end, pas;
    private final Barrier barrier;
    private final boolean barriere1, barriere2;  // false = barrière retirée (étape 4)
    private final Compteur rencontres;           // null = pas de comptage (étape 6)

    public Worker(Simulation sim, int start, int end, int pas, Barrier barrier,
                  boolean barriere1, boolean barriere2, Compteur rencontres) {
        this.sim = sim; this.start = start; this.end = end; this.pas = pas;
        this.barrier = barrier; this.barriere1 = barriere1; this.barriere2 = barriere2;
        this.rencontres = rencontres;
    }

    @Override
    public void run() {
        try {
            for (int k = 0; k < pas; k++) {
                sim.computeAccelerations(start, end);
                if (barriere1) barrier.await();   // 1 : tout le monde a fini de LIRE
                sim.updatePositions(start, end);
                if (barriere2) barrier.await();   // 2 : tout le monde a fini d'ÉCRIRE
            }
            if (rencontres != null) {
                // Après la dernière barrière, toutes les positions sont finales.
                int local = 0;                    // comptage local : aucun partage
                for (int i = start; i < end; i++)
                    if (sim.aUnVoisinProche(i)) local++;
                rencontres.ajouter(local);        // UN seul accès au verrou par thread
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
