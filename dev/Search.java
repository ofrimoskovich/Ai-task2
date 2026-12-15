import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * O2/O3: Negamax with alpha-beta pruning and iterative deepening.
 * Fixed-depth searches are deterministic and untimed; competition moves
 * retain the last fully finished iteration. O4 will add CPU-time allocation.
 */
final class Search {
    private static final int WIN_SCORE = 1_000_000;
    private static final int INF = 2_000_000;
    private static final int NO_MOVE = -1;
    // Every legal move advances a pawn; even the full game is finite.
    private static final int MAX_SEARCH_DEPTH = 96;
    private static final BooleanSupplier NEVER_STOP = () -> false;
    // Wins are much larger than the bounded nonterminal evaluation.
    private static final int MAX_EVALUATION = 10_000;

    record Result(int move, int score, long visitedNodes) {}

    /**
     * Internal O3 test/diagnostic outcome. When completedDepth is 0 in a
     * nonterminal position, score is a placeholder and move is the legal fallback.
     * visitedNodes includes work in the cancelled iteration, if any.
     */
    record IterativeResult(int move, int completedDepth, int score, long visitedNodes) {}

    private static final class SearchCancelled extends RuntimeException {
        private static final long serialVersionUID = 1L;
        SearchCancelled() {
            super(null, null, false, false);
        }
    }

    /** Per-search state, so node counts cannot leak between calls. */
    private static final class SearchContext {
        final boolean useMoveOrdering;
        final BooleanSupplier stopRequested;
        long visitedNodes;

        SearchContext(boolean useMoveOrdering, BooleanSupplier stopRequested) {
            this.useMoveOrdering = useMoveOrdering;
            this.stopRequested = stopRequested;
        }

        void checkCancelled() {
            if (stopRequested.getAsBoolean()) throw new SearchCancelled();
        }

        void enterNode() {
            checkCancelled();
            visitedNodes++;
        }
    }

    private Search() {}

    /**
     * O3 uses a provisional, conservative wall-clock budget only.
     * Official process-CPU budgeting and allocation are implemented in O4.
     */
    static int chooseMove(Game state, int remainingMs) {
        long startNanos = System.nanoTime();
        int provisionalMs = Math.max(0, Math.min(25, remainingMs / 8));
        long budgetNanos = 1_000_000L * provisionalMs;
        return searchIteratively(state, MAX_SEARCH_DEPTH,
                () -> System.nanoTime() - startNanos >= budgetNanos).move();
    }

    /**
     * Testable iterative deepening driver. The stop callback can be a clock
     * check in production or a deterministic cancellation trigger in tests.
     * Only completed results may replace the fallback/previous best move.
     */
    static IterativeResult searchIteratively(Game state, int maxDepth,
                                             BooleanSupplier stopRequested) {
        if (maxDepth < 1) throw new IllegalArgumentException("maxDepth must be positive");
        if (stopRequested == null) throw new IllegalArgumentException("stopRequested is null");

        int winner = flagWinner(state);
        if (winner != NO_MOVE) {
            return new IterativeResult(NO_MOVE, 0, terminalScore(state, winner, 0), 0);
        }
        List<Integer> legalMoves = state.moves();
        if (legalMoves.isEmpty()) return new IterativeResult(NO_MOVE, 0, -WIN_SCORE, 0);

        int bestMove = legalMoves.get(0);
        int bestScore = 0;
        int completedDepth = 0;
        long totalNodes = 0;
        int depthLimit = Math.min(maxDepth, MAX_SEARCH_DEPTH);
        for (int depth = 1; depth <= depthLimit; depth++) {
            SearchContext context = new SearchContext(true, stopRequested);
            try {
                int preferredMove = completedDepth == 0 ? NO_MOVE : bestMove;
                Result candidate = searchRoot(state, depth, preferredMove, context);
                // The entire root search must have returned before adoption.
                context.checkCancelled();
                bestMove = candidate.move();
                bestScore = candidate.score();
                completedDepth = depth;
            } catch (SearchCancelled cancelled) {
                // A cutoff returns no partial score: keep the previous result.
                break;
            } finally {
                totalNodes += context.visitedNodes;
            }

            // A score above the heuristic bound represents a proven positive
            // terminal outcome. Do not stop early for a merely favorable state.
            if (bestScore > MAX_EVALUATION && bestScore >= WIN_SCORE - depth) break;
        }
        return new IterativeResult(bestMove, completedDepth, bestScore, totalNodes);
    }

    /**
     * Search to a positive depth using alpha-beta, optionally ordering moves.
     * visitedNodes counts entries, including the root and evaluated leaves.
     */
    static Result searchAtDepth(Game state, int depth, boolean useMoveOrdering) {
        if (depth < 1) throw new IllegalArgumentException("depth must be positive");
        return searchRoot(state, depth, NO_MOVE, new SearchContext(useMoveOrdering, NEVER_STOP));
    }

    private static Result searchRoot(Game state, int depth, int preferredMove,
                                     SearchContext context) {
        context.enterNode();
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
        context.enterNode();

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
