import java.util.concurrent.Semaphore;

// Bonus : barrière réutilisable avec des sémaphores (double tourniquet)
// - mutex protège le compteur
// - tourniquet1 bloque tout le monde jusqu'à l'arrivée du dernier
// - tourniquet2 empêche un thread rapide de « doubler » au tour suivant
//   avant que tous soient sortis du tour courant
public class SemaphoreBarrier implements Barrier {
    private final int parties;
    private int count = 0;
    private final Semaphore mutex = new Semaphore(1);
    private final Semaphore tourniquet1 = new Semaphore(0);
    private final Semaphore tourniquet2 = new Semaphore(0);

    public SemaphoreBarrier(int parties) { this.parties = parties; }

    @Override
    public void await() throws InterruptedException {
        // Phase A : arrivée
        mutex.acquire();
        count++;
        if (count == parties) tourniquet1.release(parties); // le dernier ouvre pour tous
        mutex.release();
        tourniquet1.acquire();

        // Phase B : sortie (rend la barrière réutilisable)
        mutex.acquire();
        count--;
        if (count == 0) tourniquet2.release(parties);       // le dernier sorti ouvre la 2e porte
        mutex.release();
        tourniquet2.acquire();
    }
}
