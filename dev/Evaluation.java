import java.util.List;

/**
 * Shared evaluation contract; Lior owns the implementation after O1.
 * The current implementation is the supplied agent's baseline evaluation,
 * not the final heuristic or move ordering.
 */
final class Evaluation {
    private static final int MAX_EVALUATION = 10_000;

    private Evaluation() {}

    /** Nonterminal states only; score is relative to state.turn(). */
    static int evaluate(Game state) {
        int whiteScore = 100 * Long.bitCount(state.white())
                + 160 * Integer.bitCount(state.whiteFlags());
        int blackScore = 100 * Long.bitCount(state.black())
                + 160 * Integer.bitCount(state.blackFlags());
        int score = state.turn() == 0 ? whiteScore - blackScore : blackScore - whiteScore;
        return Math.max(-MAX_EVALUATION, Math.min(MAX_EVALUATION, score));
    }

    /**
     * Returns a permutation of legalMoves without modifying the input.
     * O1: preserve engine order except for a valid preferred move in first place.
     */
    static int[] orderMoves(Game state, List<Integer> legalMoves, int preferredMove) {
        int[] ordered = new int[legalMoves.size()];
        int index = 0;
        boolean hasPreferred = legalMoves.contains(preferredMove);
        if (hasPreferred) ordered[index++] = preferredMove;
        for (int move : legalMoves) {
            if (!hasPreferred || move != preferredMove) ordered[index++] = move;
        }
        return ordered;
    }
}
