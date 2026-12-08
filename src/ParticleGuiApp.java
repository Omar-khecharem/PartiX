import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;

public class ParticleGuiApp {

    static final int N = 2000;
    static final int STEPS = 100;
    static final long SEED = 42;

    private JFrame frame;
    private ParticlePanel canvas;
    private JComboBox<String> modeSelector;
    private JButton startBtn, stopBtn, resetBtn;
    private JTextArea logArea;
    private JLabel statusLabel;
    private JSpinner threadSpinner;
    private JSplitPane splitPane;

    private Simulation sim;
    private javax.swing.Timer stepTimer;
    private volatile boolean running = false;
    private int step = 0;
    private String currentMode = "";

    private double camX = 50, camY = 50;
    private static final double LERP = 0.08;

    private double[] renderX, renderY;
    private double[] tempX, tempY;

    private volatile Simulation cachedRef = null;
    private Thread stepThread = null;

    private final ConsoleToLogAreaOutputStream consoleStream = new ConsoleToLogAreaOutputStream();

    public ParticleGuiApp() {
        renderX = new double[N];
        renderY = new double[N];
        tempX   = new double[N];
        tempY   = new double[N];
        sim = new Simulation(N, SEED);
        System.arraycopy(sim.x, 0, renderX, 0, N);
        System.arraycopy(sim.y, 0, renderY, 0, N);
        buildUI();
        new Thread(this::precomputeRef, "precompute-ref").start();
    }

    private void precomputeRef() {
        try {
            Simulation r = new Simulation(N, SEED);
            for (int k = 0; k < STEPS; k++) {
                r.computeAccelerations(0, r.n);
                r.updatePositions(0, r.n);
            }
            if (cachedRef == null) cachedRef = r;
        } catch (Throwable ignored) {}
    }

    private void buildUI() {
        frame = new JFrame("ParticleGuiApp — Étapes du projet");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Étape :"));
        modeSelector = new JComboBox<>(new String[]{
                "1 — Séquentiel (référence)",
                "2 — Parallèle simple (join)",
                "3 — Moniteur (MonitorBarrier)",
                "4 — Bug sans barrière",
                "5 — LockBarrier",
                "6 — Compteur de rencontres",
                "7 — Mesures",
                "Bonus — Sémaphores"
        });
        top.add(modeSelector);
        top.add(new JLabel("  Threads :"));
        threadSpinner = new JSpinner(new SpinnerNumberModel(4, 1, 16, 1));
        top.add(threadSpinner);

        startBtn = new JButton("Démarrer");
        stopBtn  = new JButton("Arrêter");
        resetBtn = new JButton("Réinitialiser");
        stopBtn.setEnabled(false);
        top.add(startBtn);
        top.add(stopBtn);
        top.add(resetBtn);

        statusLabel = new JLabel("Prêt");
        top.add(Box.createHorizontalStrut(20));
        top.add(statusLabel);
        frame.add(top, BorderLayout.NORTH);

        canvas = new ParticlePanel();
        canvas.setBackground(Color.WHITE);
        canvas.setMinimumSize(new Dimension(200, 200));

        logArea = new JTextArea(25, 30);
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setBorder(BorderFactory.createTitledBorder("Journal (sortie de Main)"));
        scroll.setMinimumSize(new Dimension(180, 100));

        splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvas, scroll);
        splitPane.setResizeWeight(0.72);
        splitPane.setOneTouchExpandable(true);
        splitPane.setContinuousLayout(true);
        frame.add(splitPane, BorderLayout.CENTER);

        startBtn.addActionListener(this::onStart);
        stopBtn.addActionListener(this::onStop);
        resetBtn.addActionListener(this::onReset);
        modeSelector.addActionListener(e -> { if (!running) resetSimulation(); });

        frame.setSize(1250, 780);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        SwingUtilities.invokeLater(() -> splitPane.setDividerLocation(0.72));
    }

    // -------------------------------------------------------------
    //  Button handlers
    // -------------------------------------------------------------
    private void onStart(ActionEvent e) {
        if (running) return;
        resetSimulation();
        currentMode = (String) modeSelector.getSelectedItem();

        switch (currentMode.charAt(0)) {
            case '1' -> startStep1();
            case '2' -> startStep2();
            case '3' -> startStep3();
            case '4' -> startStep4();
            case '5' -> startStep5();
            case '6' -> startStep6();
            case '7' -> startStep7();
            case 'B' -> startBonus();
            default -> log("Mode inconnu.");
        }
    }

    private void onStop(ActionEvent e) {
        running = false;
        if (stepTimer != null) { stepTimer.stop(); stepTimer = null; }
        if (stepThread != null) stepThread.interrupt();
        startBtn.setEnabled(true);
        stopBtn.setEnabled(false);
        statusLabel.setText("Arrêté");
    }

    private void onReset(ActionEvent e) {
        onStop(e);
        logArea.setText("");
        resetSimulation();
        statusLabel.setText("Prêt");
    }

    private void resetSimulation() {
        running = false;
        if (stepTimer != null) { stepTimer.stop(); stepTimer = null; }
        sim = new Simulation(N, SEED);
        step = 0;
        camX = 50; camY = 50;
        System.arraycopy(sim.x, 0, renderX, 0, N);
        System.arraycopy(sim.y, 0, renderY, 0, N);
        canvas.repaint();
        startBtn.setEnabled(true);
        stopBtn.setEnabled(false);
        statusLabel.setText("Prêt");
    }

    private void log(String s) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(s + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    // -------------------------------------------------------------
    //  Authentic step execution
    // -------------------------------------------------------------
    private void runAuthenticStep(StepLogic stepLogic) {
        running = true;
        startBtn.setEnabled(false);
        stopBtn.setEnabled(true);
        statusLabel.setText("Exécution de " + currentMode + "…");

        final PrintStream originalOut = System.out;
        final PrintStream redirect = new PrintStream(consoleStream, true, StandardCharsets.UTF_8);

        stepThread = new Thread(() -> {
            try {
                System.setOut(redirect);
                stepLogic.run();
            } catch (Throwable t) {
                SwingUtilities.invokeLater(() -> log("Erreur : " + t));
            } finally {
                try { redirect.flush(); } catch (Exception ignored) {}
                consoleStream.drainRemaining();
                System.setOut(originalOut);
            }
            SwingUtilities.invokeLater(() -> {
                running = false;
                startBtn.setEnabled(true);
                stopBtn.setEnabled(false);
                statusLabel.setText(currentMode + " — terminé");
            });
        }, "step-exec");
        stepThread.start();
    }

    private interface StepLogic { void run() throws Exception; }

    private BiConsumer<Simulation, Integer> animationCallback() {
        return (sourceSim, stepNum) -> {
            if (!running) return;
            // Snapshot synchronously (safe: workers past barrier 2, no writes)
            double[] snapX = new double[N];
            double[] snapY = new double[N];
            System.arraycopy(sourceSim.x, 0, snapX, 0, N);
            System.arraycopy(sourceSim.y, 0, snapY, 0, N);
            SwingUtilities.invokeLater(() -> {
                System.arraycopy(snapX, 0, renderX, 0, N);
                System.arraycopy(snapY, 0, renderY, 0, N);
                step = stepNum;
                updateCamera();
                canvas.repaint();
                statusLabel.setText(currentMode + " — pas " + stepNum + "/" + STEPS);
            });
        };
    }

    private Simulation ensureRef() {
        Simulation r = cachedRef;
        if (r != null) return r;
        Simulation s = new Simulation(N, SEED);
        for (int k = 0; k < STEPS; k++) {
            s.computeAccelerations(0, s.n);
            s.updatePositions(0, s.n);
        }
        cachedRef = s;
        return s;
    }

    // -------------------------------------------------------------
    //  Per-step launchers
    // -------------------------------------------------------------
    private void startStep1() {
        runAuthenticStep(() -> {
            cachedRef = Main.runStep1(animationCallback());
        });
    }

    private void startStep2() {
        runAuthenticStep(() -> {
            Simulation ref = ensureRef();
            Main.runStep2(ref, animationCallback());
        });
    }

    private void startStep3() {
        runAuthenticStep(() -> {
            Simulation ref = ensureRef();
            Main.runStep3(ref, animationCallback());
        });
    }

    private void startStep4() {
        runAuthenticStep(() -> {
            Simulation ref = ensureRef();
            Main.runStep4(ref, animationCallback());
        });
    }

    private void startStep5() {
        runAuthenticStep(() -> {
            Simulation ref = ensureRef();
            Main.runStep5(ref, animationCallback());
        });
    }

    private void startStep6() {
        runAuthenticStep(() -> {
            Simulation ref = ensureRef();
            Main.runStep6_1();
            Main.runStep6_2();
            Main.runStep6_3(ref, animationCallback());
        });
    }

    private void startStep7() {
        runAuthenticStep(() -> {
            Main.runStep7(animationCallback());
        });
    }

    private void startBonus() {
        runAuthenticStep(() -> {
            Simulation ref = ensureRef();
            Main.runBonus(ref, animationCallback());
        });
    }

    // -------------------------------------------------------------
    //  Camera + Canvas
    // -------------------------------------------------------------
    private void updateCamera() {
        double cx = 0, cy = 0;
        for (int i = 0; i < N; i++) { cx += renderX[i]; cy += renderY[i]; }
        cx /= N; cy /= N;
        camX += (cx - camX) * LERP;
        camY += (cy - camY) * LERP;
    }

    private class ParticlePanel extends JPanel {
        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                               RenderingHints.VALUE_ANTIALIAS_ON);
            if (sim == null) return;

            double zoom = Math.min(getWidth(), getHeight()) / 105.0;
            double cx = getWidth() / 2.0;
            double cy = getHeight() / 2.0;

            g.setColor(new Color(30, 30, 30));
            for (int i = 0; i < N; i++) {
                double sx = (renderX[i] - camX) * zoom + cx;
                double sy = (renderY[i] - camY) * zoom + cy;
                if (sx >= -4 && sx < getWidth() + 4
                        && sy >= -4 && sy < getHeight() + 4) {
                    g.fillOval((int) sx, (int) sy, 7, 7);
                }
            }
            g.setColor(Color.DARK_GRAY);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
            g.drawString(currentMode + " — pas " + step + "/" + STEPS, 15, 25);
        }
    }

    // -------------------------------------------------------------
    //  Output stream: emits only on '\n'
    // -------------------------------------------------------------
    private class ConsoleToLogAreaOutputStream extends OutputStream {
        private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

        @Override
        public synchronized void write(int b) {
            if (b == '\n') emitLine();
            else buf.write(b);
        }

        @Override
        public synchronized void flush() {
            // No-op: emission happens only on '\n'.
        }

        public synchronized void drainRemaining() {
            if (buf.size() > 0) emitLine();
        }

        private void emitLine() {
            String line = new String(buf.toByteArray(), StandardCharsets.UTF_8).replace("\r", "");
            buf.reset();
            SwingUtilities.invokeLater(() -> {
                logArea.append(line + "\n");
                logArea.setCaretPosition(logArea.getDocument().getLength());
            });
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(ParticleGuiApp::new);
    }
}