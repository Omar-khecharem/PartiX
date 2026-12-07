// Interface commune à toutes les barrières (étapes 3, 5 et bonus)
public interface Barrier {
    void await() throws InterruptedException;
}
