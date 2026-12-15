/** Development entry point. The submission must retain this public signature. */
public final class Agent {
    private Agent() {}

    public static int chooseMove(Game state, int remainingMs) {
        return Search.chooseMove(state, remainingMs);
    }
}
