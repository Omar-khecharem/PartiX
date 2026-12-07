import java.util.concurrent.locks.ReentrantLock;

// Étape 6 : compteur partagé protégé par un ReentrantLock
public class Compteur {
    private final ReentrantLock lock = new ReentrantLock();
    private int valeur = 0;

    public void ajouter(int k) {
        lock.lock();
        try {
            valeur += k;           // lecture-modification-écriture devenue atomique
        } finally {
            lock.unlock();
        }
    }

    public int valeur() {
        lock.lock();
        try { return valeur; } finally { lock.unlock(); }
    }
}
