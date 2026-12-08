import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;

public class SwingGui {
    static final int W = 900, H = 700;
    static final double ZOOM = 6.0;
    static final double LERP = 0.08;

    final Simulation sim = new Simulation(2000, 42);
    double camX = 50, camY = 50;
    int step = 0;

    final JPanel panel = new JPanel() {
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                               RenderingHints.VALUE_ANTIALIAS_ON);

            AffineTransform old = g.getTransform();
            g.translate(W / 2.0, H / 2.0);
            g.scale(ZOOM, ZOOM);
            g.translate(-camX, -camY);

            g.setColor(Color.DARK_GRAY);
            for (int i = 0; i < sim.n; i++) {
                g.fillOval((int) Math.round(sim.x[i]),
                           (int) Math.round(sim.y[i]), 2, 2);
            }
            g.setTransform(old);
        }
    };

    public SwingGui() {
        JFrame f = new JFrame("Particules — caméra suiveuse (Swing)");
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        f.add(panel);
        f.setSize(W, H);
        f.setLocationRelativeTo(null);
        f.setVisible(true);

        // Timer runs on the EDT: one simulation step + one repaint per tick.
        // 16 ms ≈ 60 fps; adjust if the simulation is too fast.
        new javax.swing.Timer(16, e -> {
            if (step >= 100) {
                ((Timer) e.getSource()).stop();
                return;
            }
            sim.computeAccelerations(0, sim.n);
            sim.updatePositions(0, sim.n);
            step++;

            double cx = 0, cy = 0;
            for (int i = 0; i < sim.n; i++) { cx += sim.x[i]; cy += sim.y[i]; }
            cx /= sim.n; cy /= sim.n;
            camX += (cx - camX) * LERP;
            camY += (cy - camY) * LERP;

            panel.repaint();
        }).start();
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(SwingGui::new);
    }
}