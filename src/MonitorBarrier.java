// Étape 3 : barrière réutilisable avec un moniteur (synchronized / wait / notifyAll)
public class MonitorBarrier implements Barrier {
    private final int parties;   // nombre de threads attendus
    private int count = 0;       // threads arrivés dans ce tour
    private int generation = 0;  // numéro du tour

    public MonitorBarrier(int parties) { this.parties = parties; }

    @Override
    public synchronized void await() throws InterruptedException {
        int monTour = generation;      // je retiens le tour dans lequel je suis arrivé
        count++;
        if (count == parties) {        // je suis le dernier arrivé
            count = 0;                 // on prépare le tour suivant
            generation++;              // le tour change : c'est le signal de départ
            notifyAll();               // on réveille TOUS les threads en attente
        } else {
            // while (et non if) : réveils parasites possibles, et on ne repart
            // que si NOTRE tour est réellement terminé
            while (monTour == generation) {
                wait();
            }
        }
    }
}
