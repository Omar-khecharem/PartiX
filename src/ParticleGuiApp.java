import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Random;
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
    private double[] fromX, fromY, targetX, targetY;
    private static final int TRAIL_LENGTH = 10;
    private final double[][] trailX = new double[TRAIL_LENGTH][N];
    private final double[][] trailY = new double[TRAIL_LENGTH][N];
    private int trailHead, trailCount;
    private long transitionStartNanos;
    private double zoomFactor = 1.0;
    private double panX, panY;

    private volatile Simulation cachedRef = null;
    private Thread stepThread = null;

    private final ConsoleToLogAreaOutputStream consoleStream = new ConsoleToLogAreaOutputStream();

    public ParticleGuiApp() {
        renderX = new double[N];
        renderY = new double[N];
        fromX = new double[N];
        fromY = new double[N];
        targetX = new double[N];
        targetY = new double[N];
        sim = new Simulation(N, SEED);
        System.arraycopy(sim.x, 0, renderX, 0, N);
        System.arraycopy(sim.y, 0, renderY, 0, N);
        System.arraycopy(sim.x, 0, fromX, 0, N);
        System.arraycopy(sim.y, 0, fromY, 0, N);
        System.arraycopy(sim.x, 0, targetX, 0, N);
        System.arraycopy(sim.y, 0, targetY, 0, N);
        buildUI();
        stepTimer = new javax.swing.Timer(16, e -> animateFrame());
        stepTimer.start();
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
        frame = new JFrame("PartiX — Simulation spatiale");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());
        frame.getContentPane().setBackground(new Color(11, 19, 47));

        GradientPanel header = new GradientPanel(new Color(23, 43, 91), new Color(43, 37, 99));
        header.setLayout(new BorderLayout(0, 12));
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(100, 133, 211)),
                BorderFactory.createEmptyBorder(11, 18, 12, 18)));

        JPanel identity = new JPanel(new BorderLayout(12, 0));
        identity.setOpaque(false);
        JPanel brandMark = new JPanel() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setPaint(new GradientPaint(0, 0, new Color(79, 190, 255),
                        getWidth(), getHeight(), new Color(137, 111, 255)));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 13, 13);
                g.setColor(new Color(255, 255, 255, 145));
                g.setStroke(new BasicStroke(1.1f));
                g.drawOval(8, 10, 22, 16);
                g.drawOval(12, 7, 14, 23);
                g.setColor(new Color(255, 255, 255, 225));
                g.fillOval(16, 15, 7, 7);
                g.dispose();
            }
        };
        brandMark.setOpaque(false);
        brandMark.setPreferredSize(new Dimension(38, 38));
        identity.add(brandMark, BorderLayout.WEST);
        JPanel brandCopy = new JPanel(new GridLayout(2, 1, 0, 1));
        brandCopy.setOpaque(false);
        JLabel brandTitle = new JLabel("PARTIX");
        brandTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 19));
        brandTitle.setForeground(new Color(245, 248, 255));
        JLabel brandSubtitle = new JLabel("LABORATOIRE DE GRAVITATION  ·  TEMPS RÉEL");
        brandSubtitle.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 9));
        brandSubtitle.setForeground(new Color(180, 199, 240));
        brandCopy.add(brandTitle);
        brandCopy.add(brandSubtitle);
        identity.add(brandCopy, BorderLayout.CENTER);

        JPanel readyBadge = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 5));
        readyBadge.setOpaque(false);
        JLabel liveDot = new JLabel("●");
        liveDot.setForeground(new Color(102, 237, 194));
        liveDot.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        JLabel liveText = new JLabel("ENVIRONNEMENT DE SIMULATION");
        liveText.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
        liveText.setForeground(new Color(190, 210, 246));
        readyBadge.add(liveDot);
        readyBadge.add(liveText);
        identity.add(readyBadge, BorderLayout.EAST);
        header.add(identity, BorderLayout.NORTH);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        controls.setOpaque(false);
        JLabel modeLabel = controlLabel("SCÉNARIO");
        controls.add(modeLabel);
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
        modeSelector.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        modeSelector.setPreferredSize(new Dimension(260, 34));
        modeSelector.setBackground(new Color(25, 41, 83));
        modeSelector.setForeground(new Color(238, 243, 255));
        modeSelector.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(93, 119, 181)),
                BorderFactory.createEmptyBorder(2, 7, 2, 7)));
        modeSelector.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, selected, cellHasFocus);
                setBackground(selected ? new Color(51, 79, 143) : new Color(22, 38, 79));
                setForeground(new Color(238, 243, 255));
                setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
                return this;
            }
        });
        controls.add(modeSelector);
        JLabel threadsLabel = controlLabel("WORKERS");
        controls.add(Box.createHorizontalStrut(8));
        controls.add(threadsLabel);
        threadSpinner = new JSpinner(new SpinnerNumberModel(4, 1, 16, 1));
        threadSpinner.setPreferredSize(new Dimension(74, 34));
        JComponent spinnerEditor = threadSpinner.getEditor();
        if (spinnerEditor instanceof JSpinner.DefaultEditor) {
            JFormattedTextField field = ((JSpinner.DefaultEditor) spinnerEditor).getTextField();
            field.setBackground(new Color(25, 41, 83));
            field.setForeground(new Color(238, 243, 255));
            field.setCaretColor(new Color(123, 212, 255));
            field.setBorder(BorderFactory.createEmptyBorder(2, 7, 2, 3));
        }
        threadSpinner.setBorder(BorderFactory.createLineBorder(new Color(93, 119, 181)));
        for (Component part : threadSpinner.getComponents()) {
            part.setBackground(new Color(35, 57, 105));
            if (part instanceof JButton) {
                ((JButton) part).setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 4));
                ((JButton) part).setFocusPainted(false);
            }
        }
        controls.add(threadSpinner);
        JSeparator separator = new JSeparator(SwingConstants.VERTICAL);
        separator.setForeground(new Color(104, 126, 181));
        separator.setPreferredSize(new Dimension(1, 24));
        controls.add(Box.createHorizontalStrut(7));
        controls.add(separator);
        controls.add(Box.createHorizontalStrut(3));

        startBtn = new StudioButton("▶  Démarrer", new Color(37, 153, 183));
        stopBtn  = new StudioButton("Arrêter", new Color(147, 75, 104));
        resetBtn = new StudioButton("Réinitialiser", new Color(57, 78, 132));
        stopBtn.setEnabled(false);
        controls.add(startBtn);
        controls.add(stopBtn);
        controls.add(resetBtn);

        statusLabel = new JLabel("Prêt");
        statusLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        statusLabel.setForeground(new Color(209, 229, 255));
        statusLabel.setOpaque(true);
        statusLabel.setBackground(new Color(35, 57, 105));
        statusLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(101, 133, 194)),
                BorderFactory.createEmptyBorder(5, 9, 5, 9)));
        controls.add(Box.createHorizontalStrut(5));
        controls.add(statusLabel);
        header.add(controls, BorderLayout.CENTER);
        frame.add(header, BorderLayout.NORTH);

        canvas = new ParticlePanel();
        canvas.setBackground(new Color(12, 22, 57));
        canvas.setMinimumSize(new Dimension(200, 200));

        logArea = new JTextArea(25, 30);
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setBackground(new Color(15, 26, 59));
        logArea.setForeground(new Color(199, 214, 241));
        logArea.setCaretColor(new Color(112, 213, 255));
        logArea.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(new Color(15, 26, 59));
        scroll.setMinimumSize(new Dimension(180, 100));

        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.setBackground(new Color(15, 26, 59));
        logPanel.setBorder(BorderFactory.createLineBorder(new Color(56, 76, 130)));
        JPanel logHeader = new JPanel(new BorderLayout());
        logHeader.setBackground(new Color(22, 38, 79));
        logHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(56, 76, 130)),
                BorderFactory.createEmptyBorder(11, 12, 11, 12)));
        JLabel logTitle = new JLabel("JOURNAL D’EXÉCUTION");
        logTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        logTitle.setForeground(new Color(221, 231, 251));
        JLabel logTag = new JLabel("CONSOLE");
        logTag.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
        logTag.setForeground(new Color(126, 186, 239));
        logHeader.add(logTitle, BorderLayout.WEST);
        logHeader.add(logTag, BorderLayout.EAST);
        logPanel.add(logHeader, BorderLayout.NORTH);
        logPanel.add(scroll, BorderLayout.CENTER);

        splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvas, logPanel);
        splitPane.setResizeWeight(0.72);
        splitPane.setOneTouchExpandable(true);
        splitPane.setContinuousLayout(true);
        splitPane.setBorder(BorderFactory.createEmptyBorder());
        splitPane.setDividerSize(7);
        splitPane.setBackground(new Color(11, 19, 47));
        frame.add(splitPane, BorderLayout.CENTER);

        startBtn.addActionListener(this::onStart);
        stopBtn.addActionListener(this::onStop);
        resetBtn.addActionListener(this::onReset);
        modeSelector.addActionListener(e -> {
            if (!running) resetSimulation();
            canvas.repaint();
        });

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
        sim = new Simulation(N, SEED);
        step = 0;
        currentMode = "";
        camX = 50; camY = 50;
        panX = 0; panY = 0;
        zoomFactor = 1.0;
        trailHead = 0; trailCount = 0;
        transitionStartNanos = 0;
        System.arraycopy(sim.x, 0, renderX, 0, N);
        System.arraycopy(sim.y, 0, renderY, 0, N);
        System.arraycopy(sim.x, 0, fromX, 0, N);
        System.arraycopy(sim.y, 0, fromY, 0, N);
        System.arraycopy(sim.x, 0, targetX, 0, N);
        System.arraycopy(sim.y, 0, targetY, 0, N);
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
                System.arraycopy(renderX, 0, fromX, 0, N);
                System.arraycopy(renderY, 0, fromY, 0, N);
                System.arraycopy(snapX, 0, targetX, 0, N);
                System.arraycopy(snapY, 0, targetY, 0, N);
                trailHead = (trailHead + 1) % TRAIL_LENGTH;
                System.arraycopy(snapX, 0, trailX[trailHead], 0, N);
                System.arraycopy(snapY, 0, trailY[trailHead], 0, N);
                trailCount = Math.min(trailCount + 1, TRAIL_LENGTH);
                step = stepNum;
                transitionStartNanos = System.nanoTime();
                statusLabel.setText(currentMode + " — pas " + stepNum + "/" + STEPS);
            });
        };
    }

    private void animateFrame() {
        if (transitionStartNanos != 0) {
            double t = Math.min(1.0, (System.nanoTime() - transitionStartNanos) / 55_000_000.0);
            for (int i = 0; i < N; i++) {
                renderX[i] = fromX[i] + (targetX[i] - fromX[i]) * t;
                renderY[i] = fromY[i] + (targetY[i] - fromY[i]) * t;
            }
        }
        updateCamera();
        canvas.repaint();
    }

    private static JLabel controlLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
        label.setForeground(new Color(179, 197, 235));
        return label;
    }

    private static class GradientPanel extends JPanel {
        private final Color start;
        private final Color end;

        GradientPanel(Color start, Color end) {
            this.start = start;
            this.end = end;
            setOpaque(false);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setPaint(new GradientPaint(0, 0, start, getWidth(), getHeight(), end));
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(new Color(255, 255, 255, 13));
            g.drawLine(0, 0, getWidth(), 0);
            g.dispose();
            super.paintComponent(g0);
        }
    }

    private static class StudioButton extends JButton {
        private final Color accent;

        StudioButton(String text, Color accent) {
            super(text);
            this.accent = accent;
            setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
            setForeground(new Color(250, 252, 255));
            setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color top = getModel().isPressed() ? accent.darker() : accent;
            Color bottom = top.darker();
            g.setComposite(AlphaComposite.SrcOver.derive(isEnabled() ? 1f : 0.48f));
            g.setPaint(new GradientPaint(0, 0, top, 0, getHeight(), bottom));
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            if (getModel().isRollover() && isEnabled()) {
                g.setColor(new Color(255, 255, 255, 30));
                g.fillRoundRect(1, 1, getWidth() - 3, getHeight() / 2, 9, 9);
            }
            g.setColor(new Color(218, 234, 255, 85));
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            g.dispose();
            super.paintComponent(g0);
        }
    }

    private String displayedThreadCount() {
        String mode = currentMode.isEmpty()
                ? String.valueOf(modeSelector.getSelectedItem()) : currentMode;
        if (mode.startsWith("1")) return "1";
        if (mode.startsWith("2")) return "2 → 4";
        if (mode.startsWith("7")) return "4";
        if (mode.startsWith("6") || mode.startsWith("3") || mode.startsWith("4")
                || mode.startsWith("5") || mode.startsWith("B")) return "4";
        return String.valueOf(threadSpinner.getValue());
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
        private final float[] starX = new float[420];
        private final float[] starY = new float[420];
        private final float[] starSize = new float[420];
        private final float[] starGlow = new float[420];
        private final Color[] planetColors = new Color[N];
        private final float[] planetDepth = new float[N];
        private final float[] planetSize = new float[N];
        private final Color[] palette = {
                new Color(69, 169, 255), new Color(56, 221, 226),
                new Color(255, 164, 83), new Color(244, 91, 83),
                new Color(178, 113, 255), new Color(255, 207, 123),
                new Color(105, 130, 255)
        };
        private Point dragOrigin;

        ParticlePanel() {
            Random random = new Random(0x51A7L);
            for (int i = 0; i < starX.length; i++) {
                starX[i] = random.nextFloat();
                starY[i] = random.nextFloat();
                starSize[i] = 0.35f + random.nextFloat() * 1.35f;
                starGlow[i] = 0.22f + random.nextFloat() * 0.65f;
            }
            for (int i = 0; i < N; i++) {
                int hash = i * 0x9E3779B9 + 0x7F4A7C15;
                hash ^= hash >>> 16;
                planetColors[i] = palette[Math.floorMod(hash, palette.length)];
                planetDepth[i] = 0.78f + ((hash >>> 8) & 255) / 580.0f;
                planetSize[i] = 0.34f + ((hash >>> 20) & 255) / 850.0f;
            }
            MouseAdapter cameraControls = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        dragOrigin = e.getPoint();
                        setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    }
                }

                @Override public void mouseReleased(MouseEvent e) {
                    dragOrigin = null;
                    setCursor(Cursor.getDefaultCursor());
                }

                @Override public void mouseDragged(MouseEvent e) {
                    if (dragOrigin == null) return;
                    panX += e.getX() - dragOrigin.x;
                    panY += e.getY() - dragOrigin.y;
                    dragOrigin = e.getPoint();
                    repaint();
                }

                @Override public void mouseWheelMoved(MouseWheelEvent e) {
                    double oldZoom = Math.min(getWidth(), getHeight()) / 105.0 * zoomFactor;
                    zoomFactor = Math.max(0.35, Math.min(8.0,
                            zoomFactor * Math.pow(1.12, -e.getPreciseWheelRotation())));
                    double newZoom = Math.min(getWidth(), getHeight()) / 105.0 * zoomFactor;
                    panX = e.getX() - getWidth() / 2.0
                            - (e.getX() - getWidth() / 2.0 - panX) * newZoom / oldZoom;
                    panY = e.getY() - getHeight() / 2.0
                            - (e.getY() - getHeight() / 2.0 - panY) * newZoom / oldZoom;
                    repaint();
                }
            };
            addMouseListener(cameraControls);
            addMouseMotionListener(cameraControls);
            addMouseWheelListener(cameraControls);
            setToolTipText("Molette : zoom  •  Glisser : déplacer la caméra");
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                               RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            if (sim == null || getWidth() <= 0 || getHeight() <= 0) {
                g.dispose();
                return;
            }

            paintSpace(g);
            double zoom = Math.min(getWidth(), getHeight()) / 105.0 * zoomFactor;
            double cx = getWidth() / 2.0;
            double cy = getHeight() / 2.0;

            paintTrails(g, zoom, cx, cy);
            for (int i = 0; i < N; i++) {
                double sx = (renderX[i] - camX) * zoom + cx + panX;
                double sy = (renderY[i] - camY) * zoom + cy + panY;
                if (sx < -14 || sx >= getWidth() + 14 || sy < -14 || sy >= getHeight() + 14)
                    continue;
                paintPlanet(g, i, sx, sy, zoom);
            }
            paintHud(g);
            g.dispose();
        }

        private void paintSpace(Graphics2D g) {
            g.setPaint(new GradientPaint(0, 0, new Color(32, 57, 117),
                    getWidth(), getHeight(), new Color(18, 40, 91)));
            g.fillRect(0, 0, getWidth(), getHeight());
            paintNebula(g, 0.19, 0.33, 0.44, 0.47,
                    new Color(54, 91, 214, 76), new Color(74, 66, 171, 0));
            paintNebula(g, 0.77, 0.67, 0.37, 0.38,
                    new Color(28, 145, 190, 62), new Color(34, 96, 165, 0));
            paintNebula(g, 0.64, 0.15, 0.25, 0.32,
                    new Color(163, 75, 181, 52), new Color(111, 54, 155, 0));
            paintNebula(g, 0.41, 0.79, 0.35, 0.24,
                    new Color(56, 108, 191, 38), new Color(57, 84, 150, 0));
            long twinkle = System.nanoTime() / 800_000_000L;
            for (int i = 0; i < starX.length; i++) {
                float pulse = (float) (0.72 + 0.28 * Math.sin(i * 1.73 + twinkle * 0.16));
                int alpha = Math.max(28, Math.min(220, (int) (starGlow[i] * pulse * 220)));
                Color starColor = i % 13 == 0 ? new Color(255, 213, 160, alpha)
                        : i % 7 == 0 ? new Color(155, 235, 255, alpha)
                        : new Color(203, 220, 255, alpha);
                g.setColor(starColor);
                int x = (int) (starX[i] * getWidth());
                int y = (int) (starY[i] * getHeight());
                float size = starSize[i];
                g.fill(new Ellipse2D.Float(x, y, size, size));
                if (size > 1.35f) {
                    g.setColor(new Color(starColor.getRed(), starColor.getGreen(),
                            starColor.getBlue(), alpha / 4));
                    g.drawLine(x - 2, y, x + 3, y);
                    g.drawLine(x, y - 2, x, y + 3);
                }
            }
        }

        private void paintNebula(Graphics2D g, double x, double y, double rx, double ry,
                                 Color center, Color edge) {
            float radius = (float) (Math.max(getWidth() * rx, getHeight() * ry) * 0.9);
            Point2D point = new Point2D.Float((float) (getWidth() * x), (float) (getHeight() * y));
            g.setPaint(new RadialGradientPaint(point, radius,
                    new float[]{0f, 0.5f, 1f},
                    new Color[]{center, new Color(center.getRed(), center.getGreen(),
                            center.getBlue(), center.getAlpha() / 3), edge}));
            g.fillOval((int) (getWidth() * x - getWidth() * rx),
                    (int) (getHeight() * y - getHeight() * ry),
                    (int) (getWidth() * rx * 2), (int) (getHeight() * ry * 2));
        }

        private void paintTrails(Graphics2D g, double zoom, double cx, double cy) {
            if (trailCount < 2) return;
            g.setStroke(new BasicStroke(0.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int segments = Math.min(trailCount - 1, 6);
            for (int i = 0; i < N; i++) {
                Color base = planetColors[i];
                for (int age = segments; age > 0; age--) {
                    int newer = Math.floorMod(trailHead - (age - 1), TRAIL_LENGTH);
                    int older = Math.floorMod(trailHead - age, TRAIL_LENGTH);
                    int alpha = 10 + (segments - age) * 6;
                    g.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), alpha));
                    int x1 = (int) ((trailX[older][i] - camX) * zoom + cx + panX);
                    int y1 = (int) ((trailY[older][i] - camY) * zoom + cy + panY);
                    int x2 = (int) ((trailX[newer][i] - camX) * zoom + cx + panX);
                    int y2 = (int) ((trailY[newer][i] - camY) * zoom + cy + panY);
                    g.drawLine(x1, y1, x2, y2);
                }
            }
        }

        private void paintPlanet(Graphics2D g, int index, double x, double y, double zoom) {
            Color base = planetColors[index];
            float radius = (float) Math.max(1.7, Math.min(5.4, zoom * planetSize[index]))
                    * planetDepth[index];
            float glowRadius = radius * 2.3f;
            g.setPaint(new RadialGradientPaint(new Point2D.Float((float) x, (float) y),
                    glowRadius, new float[]{0f, 0.42f, 1f},
                    new Color[]{new Color(base.getRed(), base.getGreen(), base.getBlue(), 42),
                            new Color(base.getRed(), base.getGreen(), base.getBlue(), 12),
                            new Color(base.getRed(), base.getGreen(), base.getBlue(), 0)}));
            g.fill(new Ellipse2D.Float((float) x - glowRadius, (float) y - glowRadius,
                    glowRadius * 2, glowRadius * 2));

            float lightX = (float) (x - radius * 0.38);
            float lightY = (float) (y - radius * 0.42);
            g.setPaint(new RadialGradientPaint(new Point2D.Float(lightX, lightY), radius * 1.65f,
                    new float[]{0f, 0.42f, 0.76f, 1f},
                    new Color[]{new Color(255, 255, 255, 245),
                            new Color(Math.min(255, base.getRed() + 55),
                                    Math.min(255, base.getGreen() + 48),
                                    Math.min(255, base.getBlue() + 38)),
                            base, new Color(base.getRed() / 3, base.getGreen() / 3,
                                    base.getBlue() / 2)}));
            Ellipse2D sphere = new Ellipse2D.Float((float) x - radius, (float) y - radius,
                    radius * 2, radius * 2);
            g.fill(sphere);

            if (radius > 2.8f) {
                Shape oldClip = g.getClip();
                g.clip(sphere);
                g.setColor(new Color(255, 255, 255, 22));
                g.fillOval((int) (x - radius * 1.1), (int) (y - radius * 0.24),
                        (int) (radius * 2.2), Math.max(1, (int) (radius * 0.22)));
                g.setColor(new Color(12, 20, 48, 34));
                g.fillOval((int) (x - radius * 1.1), (int) (y + radius * 0.4),
                        (int) (radius * 2.2), Math.max(1, (int) (radius * 0.18)));
                g.setClip(oldClip);
            }
            g.setColor(new Color(210, 230, 255, 100));
            g.setStroke(new BasicStroke(0.55f));
            g.draw(sphere);
        }

        private void paintHud(Graphics2D g) {
            String threads = displayedThreadCount();
            int x = 18, y = 18, width = 316, height = 154;
            g.setPaint(new GradientPaint(x, y, new Color(27, 46, 99, 242),
                    x, y + height, new Color(17, 31, 72, 238)));
            g.fillRoundRect(x, y, width, height, 17, 17);
            g.setColor(new Color(144, 178, 242, 145));
            g.drawRoundRect(x, y, width, height, 17, 17);

            g.setColor(new Color(92, 207, 255));
            g.fillRoundRect(x + 13, y + 13, 3, 20, 3, 3);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
            g.setColor(new Color(224, 235, 255));
            g.drawString("TÉLÉMÉTRIE  /  EN DIRECT", x + 25, y + 27);
            String state = running ? "ACTIF" : step >= STEPS ? "TERMINÉ" : "PRÊT";
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
            FontMetrics stateMetrics = g.getFontMetrics();
            int badgeWidth = stateMetrics.stringWidth(state) + 18;
            int badgeX = x + width - badgeWidth - 13;
            g.setColor(running ? new Color(40, 112, 111, 185) : new Color(45, 66, 112, 205));
            g.fillRoundRect(badgeX, y + 12, badgeWidth, 21, 10, 10);
            g.setColor(running ? new Color(151, 255, 218) : new Color(184, 209, 250));
            g.drawString(state, badgeX + 9, y + 26);
            g.setColor(new Color(155, 183, 238, 85));
            g.drawLine(x + 13, y + 40, x + width - 13, y + 40);

            int col1 = x + 16, col2 = x + 172;
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 8));
            g.setColor(new Color(158, 185, 231));
            g.drawString("PARTICULES", col1, y + 57);
            g.drawString("TEMPS SIMULÉ", col2, y + 57);
            g.drawString("THREADS", col1, y + 104);
            g.drawString("PAS", col2, y + 104);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
            g.setColor(new Color(247, 250, 255));
            g.drawString(String.format(Locale.ROOT, "%,d", N), col1, y + 79);
            g.drawString(String.format(Locale.ROOT, "%.2f s", step * Simulation.DT), col2, y + 79);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            g.setColor(new Color(199, 224, 255));
            g.drawString(threads, col1, y + 126);
            g.drawString(step + " / " + STEPS, col2, y + 126);
            g.setColor(new Color(135, 161, 213, 90));
            g.drawLine(x + 158, y + 49, x + 158, y + 130);

            int barX = x + 15, barY = y + 137, barWidth = width - 30;
            g.setColor(new Color(117, 146, 202, 80));
            g.fillRoundRect(barX, barY, barWidth, 4, 4, 4);
            int progressWidth = (int) (barWidth * Math.max(0, Math.min(1, step / (double) STEPS)));
            if (progressWidth > 0) {
                g.setPaint(new GradientPaint(barX, barY, new Color(83, 221, 229),
                        barX + Math.max(progressWidth, 1), barY + 4, new Color(126, 145, 255)));
                g.fillRoundRect(barX, barY, progressWidth, 4, 4, 4);
            }

            String controls = "MOLETTE  ZOOM     ·     GLISSER  DÉPLACER";
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 10));
            FontMetrics metrics = g.getFontMetrics();
            int controlX = getWidth() - metrics.stringWidth(controls) - 26;
            g.setColor(new Color(22, 38, 82, 212));
            g.fillRoundRect(controlX - 10, getHeight() - 34, metrics.stringWidth(controls) + 20, 23, 10, 10);
            g.setColor(new Color(193, 212, 247));
            g.drawString(controls, controlX, getHeight() - 19);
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