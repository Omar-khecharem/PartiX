import java.util.function.BiConsumer;

public class Worker extends Thread {
    private final Simulation sim;
    private final int start, end, pas;
    private final Barrier barrier;
    private final boolean barriere1, barriere2;
    private final Compteur rencontres;
    private volatile BiConsumer<Simulation, Integer> onStep;

    public Worker(Simulation sim, int start, int end, int pas, Barrier barrier,
                  boolean barriere1, boolean barriere2, Compteur rencontres) {
        this.sim = sim; this.start = start; this.end = end; this.pas = pas;
        this.barrier = barrier; this.barriere1 = barriere1; this.barriere2 = barriere2;
        this.rencontres = rencontres;
    }

    public void setOnStep(BiConsumer<Simulation, Integer> cb) { this.onStep = cb; }

    @Override
    public void run() {
        try {
            for (int k = 0; k < pas; k++) {
                sim.computeAccelerations(start, end);
                if (barriere1) barrier.await();
                sim.updatePositions(start, end);
                if (barriere2) barrier.await();

                BiConsumer<Simulation, Integer> cb = onStep;
                if (cb != null) cb.accept(sim, k + 1);
            }
            if (rencontres != null) {
                int local = 0;
                for (int i = start; i < end; i++)
                    if (sim.aUnVoisinProche(i)) local++;
                rencontres.ajouter(local);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}