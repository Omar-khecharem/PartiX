import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

// Étape 5 : même logique que MonitorBarrier, avec ReentrantLock + Condition
public class LockBarrier implements Barrier {
    private final int parties;
    private int count = 0;
    private int generation = 0;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition tourTermine = lock.newCondition();

    public LockBarrier(int parties) { this.parties = parties; }

    @Override
    public void await() throws InterruptedException {
        lock.lock();
        try {
            int monTour = generation;
            count++;
            if (count == parties) {
                count = 0;
                generation++;
                tourTermine.signalAll();          // équivalent de notifyAll()
            } else {
                while (monTour == generation) {
                    tourTermine.await();          // équivalent de wait() : libère le verrou
                }
            }
        } finally {
            lock.unlock();                        // toujours libéré, même en cas d'exception
        }
    }
}
