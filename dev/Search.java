import java.util.List;

/**
 * O2: deterministic fixed-depth Negamax with alpha-beta pruning.
 * Scores are always relative to the side to move. Iterative deepening
 * and CPU-time allocation are separate O3/O4 tasks.
 */
final class Search {
    private static final int WIN_SCORE = 1_000_000;
    private static final int INF = 2_000_000;
    private static final int NO_MOVE = -1;
    private static final int STARTER_DEPTH = 2;

    record Result(int move, int score, long visitedNodes) {}

    /** Per-search state, so node counts cannot leak between calls. */
    private static final class SearchContext {
        final boolean useMoveOrdering;
        long visitedNodes;

        SearchContext(boolean useMoveOrdering) {
            this.useMoveOrdering = useMoveOrdering;
        }
    }

    private Search() {}

    /** Temporary fixed-depth entry point; remainingMs will be enforced in O4. */
    static int chooseMove(Game state, int remainingMs) {
        return searchAtDepth(state, STARTER_DEPTH, false).move();
    }

    /**
     * Search to a positive depth using alpha-beta, optionally ordering moves.
     * visitedNodes counts entries, including the root and evaluated leaves.
     */
    static Result searchAtDepth(Game state, int depth, boolean useMoveOrdering) {
        if (depth < 1) throw new IllegalArgumentException("depth must be positive");
        return searchRoot(state, depth, NO_MOVE, new SearchContext(useMoveOrdering));
    }

    private static Result searchRoot(Game state, int depth, int preferredMove,
                                     SearchContext context) {
        context.visitedNodes++;
        int flagWinner = flagWinner(state);
        if (flagWinner != NO_MOVE) {
            return new Result(NO_MOVE, terminalScore(state, flagWinner, 0),
                              context.visitedNodes);
        }

        List<Integer> legalMoves = state.moves();
        if (legalMoves.isEmpty()) {
            return new Result(NO_MOVE, -WIN_SCORE, context.visitedNodes);
        }

        int alpha = -INF;
        int beta = INF;
        int bestScore = -INF;
        int bestMove = NO_MOVE;
        int[] moves = movesForSearch(state, legalMoves, preferredMove, context);
        for (int move : moves) {
            // A child is evaluated from its own (opposite) point of view.
            int score = -negamax(state.play(move), depth - 1, -beta, -alpha,
                                 1, context);
            if (score > bestScore) {
                bestScore = score;
                bestMove = move;
            }
            alpha = Math.max(alpha, bestScore);
            // Root has the full window; retain the same rule as internal nodes.
            if (alpha >= beta) break;
        }
        return new Result(bestMove, bestScore, context.visitedNodes);
    }

    private static int negamax(Game state, int depth, int alpha, int beta,
                               int ply, SearchContext context) {
        context.visitedNodes++;

        // Terminal states must be scored before the depth cutoff, even at depth 0.
        int flagWinner = flagWinner(state);
        if (flagWinner != NO_MOVE) {
            return terminalScore(state, flagWinner, ply);
        }
        List<Integer> legalMoves = state.moves();
        if (legalMoves.isEmpty()) return -WIN_SCORE + ply;
        if (depth == 0) return Evaluation.evaluate(state);

        int bestScore = -INF;
        int[] moves = movesForSearch(state, legalMoves, NO_MOVE, context);
        for (int move : moves) {
            int score = -negamax(state.play(move), depth - 1, -beta, -alpha,
                                 ply + 1, context);
            bestScore = Math.max(bestScore, score);
            alpha = Math.max(alpha, bestScore);
            // Remaining siblings cannot affect the ancestor's decision.
            if (alpha >= beta) break;
        }
        return bestScore;
    }

    /** Same precedence as Game.winner(), without regenerating legal moves. */
    private static int flagWinner(Game state) {
        if (state.whiteFlags() == 3) return 0;
        if (state.blackFlags() == 3) return 1;
        return NO_MOVE;
    }

    private static int terminalScore(Game state, int winner, int ply) {
        return winner == state.turn() ? WIN_SCORE - ply : -WIN_SCORE + ply;
    }

    private static int[] movesForSearch(Game state, List<Integer> legalMoves,
                                       int preferredMove, SearchContext context) {
        if (context.useMoveOrdering) {
            return Evaluation.orderMoves(state, legalMoves, preferredMove);
        }
        int[] moves = new int[legalMoves.size()];
        for (int i = 0; i < legalMoves.size(); i++) moves[i] = legalMoves.get(i);
        return moves;
    }
}
