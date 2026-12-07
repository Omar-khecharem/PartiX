// Classe FOURNIE : version séquentielle de référence (étape 1)
public class Sequentiel {
    public static void main(String[] args) {
        Simulation sim = new Simulation(2000, 42);
        long t0 = System.nanoTime();
        for (int k = 0; k < 100; k++) {
            sim.computeAccelerations(0, sim.n);
            sim.updatePositions(0, sim.n);
        }
        System.out.println("Temps : " + (System.nanoTime() - t0) / 1e6 + " ms");
    }
}
