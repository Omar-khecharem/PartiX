import java.util.Random;

// Classe FOURNIE (non modifiée, seul l'import java.util.Random a été ajouté pour compiler)
public class Simulation {
    static final double DT = 0.01, EPS2 = 0.01, SEUIL = 0.5;
    final int n;
    final double[] x, y, vx, vy, ax, ay;

    public Simulation(int n, long seed) {
        this.n = n;
        x = new double[n]; y = new double[n]; vx = new double[n]; vy = new double[n];
        ax = new double[n]; ay = new double[n];
        Random r = new Random(seed); // même graine = mêmes positions de départ
        for (int i = 0; i < n; i++) { x[i] = r.nextDouble() * 100; y[i] = r.nextDouble() * 100; }
    }

    // Phase 1 : attraction totale subie par les particules start..end-1 (LIT toutes les positions)
    void computeAccelerations(int start, int end) {
        for (int i = start; i < end; i++) {
            double axi = 0, ayi = 0;
            for (int j = 0; j < n; j++) {
                if (i == j) continue;
                double dx = x[j] - x[i], dy = y[j] - y[i];
                double d2 = dx * dx + dy * dy + EPS2;
                double f = 1.0 / (d2 * Math.sqrt(d2));
                axi += dx * f; ayi += dy * f;
            }
            ax[i] = axi; ay[i] = ayi;
        }
    }

    // Phase 2 : déplacement des particules start..end-1 (ÉCRIT leurs positions)
    void updatePositions(int start, int end) {
        for (int i = start; i < end; i++) {
            vx[i] += ax[i] * DT; vy[i] += ay[i] * DT;
            x[i] += vx[i] * DT; y[i] += vy[i] * DT;
        }
    }

    // Vrai si la particule i est à moins de SEUIL d'une autre particule
    boolean aUnVoisinProche(int i) {
        for (int j = 0; j < n; j++) {
            if (j == i) continue;
            double dx = x[j] - x[i], dy = y[j] - y[i];
            if (dx * dx + dy * dy < SEUIL * SEUIL) return true;
        }
        return false;
    }

    // Plus grand écart de position avec une autre simulation (pour comparer deux versions)
    double ecartMax(Simulation autre) {
        double m = 0;
        for (int i = 0; i < n; i++)
            m = Math.max(m, Math.max(Math.abs(x[i] - autre.x[i]), Math.abs(y[i] - autre.y[i])));
        return m;
    }
}
