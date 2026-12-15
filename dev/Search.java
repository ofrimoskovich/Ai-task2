import java.util.List;

/**
 * O1 development scaffold owned by Ofri. Fixed-depth reference search only.
 * Alpha-beta, iterative deepening and CPU budgeting will be implemented in O2-O4.
 */
final class Search {
    private static final int WIN_SCORE = 1_000_000;
    private static final int INF = 2_000_000;
    private static final int NO_MOVE = -1;
    private static final int STARTER_DEPTH = 2;

    record Result(int move, int score, long visitedNodes) {}

    private Search() {}

    /** O1 is a fixed-depth baseline; remainingMs is not enforced until O4. */
    static int chooseMove(Game state, int remainingMs) {
        return searchAtDepth(state, STARTER_DEPTH, false).move();
    }

    /**
     * Deterministic reference search at a positive depth.
     * Scores are relative to the side to move; visitedNodes includes the root.
     */
    static Result searchAtDepth(Game state, int depth, boolean useMoveOrdering) {
        if (depth < 1) throw new IllegalArgumentException("depth must be positive");
        return referenceSearch(state, depth, 0, useMoveOrdering);
    }

    private static Result referenceSearch(Game state, int depth, int ply,
                                          boolean useMoveOrdering) {
        // Match Game.winner() while avoiding a second move-generation pass.
        if (state.whiteFlags() == 3 || state.blackFlags() == 3) {
            int winner = state.whiteFlags() == 3 ? 0 : 1;
            int score = winner == state.turn() ? WIN_SCORE - ply : -WIN_SCORE + ply;
            return new Result(NO_MOVE, score, 1);
        }

        List<Integer> legalMoves = state.moves();
        if (legalMoves.isEmpty()) return new Result(NO_MOVE, -WIN_SCORE + ply, 1);
        if (depth == 0) return new Result(NO_MOVE, Evaluation.evaluate(state), 1);

        int[] ordered = useMoveOrdering
                ? Evaluation.orderMoves(state, legalMoves, NO_MOVE)
                : legalMoves.stream().mapToInt(Integer::intValue).toArray();
        int bestMove = ordered[0];
        int bestScore = -INF;
        long nodes = 1;
        for (int move : ordered) {
            Result child = referenceSearch(state.play(move), depth - 1, ply + 1,
                                            useMoveOrdering);
            nodes += child.visitedNodes();
            int score = -child.score();
            if (score > bestScore) {
                bestScore = score;
                bestMove = move;
            }
        }
        return new Result(bestMove, bestScore, nodes);
    }
}
