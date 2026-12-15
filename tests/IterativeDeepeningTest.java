import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Deterministic O3 checks. No wall-clock thresholds are used as correctness assertions. */
public final class IterativeDeepeningTest {
    private static int passed;

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        passed++;
    }

    private static long bit(String square) {
        return 1L << (8 * (square.charAt(1) - '1') + square.charAt(0) - 'a');
    }

    private static Game position() {
        return new Game(bit("a3") | bit("h2"), bit("b4") | bit("e7"), 0, 0, 0);
    }

    private static void completedDepthTests() {
        Game state = position();
        long previousNodes = 0;
        for (int depth = 1; depth <= 4; depth++) {
            Search.IterativeResult iterative = Search.searchIteratively(state, depth, () -> false);
            Search.Result fixed = Search.searchAtDepth(state, depth, true);
            check(iterative.completedDepth() == depth, "all depths completed: " + depth);
            check(iterative.score() == fixed.score(), "same fixed-depth score: " + depth);
            check(state.moves().contains(iterative.move()), "legal move");
            // Test true selected value independently, using a full child window.
            int childScore = depth == 1
                    ? -Evaluation.evaluate(state.play(iterative.move()))
                    : -Search.searchAtDepth(state.play(iterative.move()), depth - 1, true).score();
            check(childScore == iterative.score(), "selected move has the reported score");
            check(iterative.visitedNodes() > previousNodes,
                  "cumulative iteration node count increases");
            if (depth == 1) {
                check(iterative.visitedNodes() == fixed.visitedNodes(),
                      "depth 1 counts exactly its search nodes");
            }
            previousNodes = iterative.visitedNodes();
            check(iterative.equals(Search.searchIteratively(state, depth, () -> false)),
                  "deterministic completed iterations");
        }
    }

    private static void cancellationTests() {
        Game state = position();
        Search.IterativeResult zero = Search.searchIteratively(state, 4, () -> true);
        check(zero.completedDepth() == 0, "cancel before first iteration");
        check(zero.move() == state.moves().get(0), "initial legal fallback");
        check(zero.visitedNodes() == 0, "no visited nodes before first entry");

        AtomicInteger calls = new AtomicInteger();
        BooleanSupplier countOnly = () -> { calls.incrementAndGet(); return false; };
        Search.IterativeResult one = Search.searchIteratively(state, 1, countOnly);
        int firstIterationChecks = calls.get();
        check(one.completedDepth() == 1, "depth 1 completed");
        check(one.score() == Search.searchAtDepth(state, 1, true).score(),
              "completed first iteration has exact score");

        // Interrupt after a few entries into depth 2, not before depth 1.
        AtomicInteger partialCalls = new AtomicInteger();
        Search.IterativeResult partial = Search.searchIteratively(state, 4,
                () -> partialCalls.incrementAndGet() > firstIterationChecks + 3);
        check(partial.completedDepth() == 1, "partial depth 2 must not replace depth 1");
        check(partial.move() == one.move(), "keep last completed best move");
        check(partial.score() == one.score(), "keep last completed score");
        check(partial.visitedNodes() > one.visitedNodes(), "includes partial iteration work");

        // Even if all nodes of the next iteration were visited, cancellation at
        // the final checkpoint must not publish a result after the deadline.
        AtomicInteger firstTwo = new AtomicInteger();
        Search.IterativeResult two = Search.searchIteratively(state, 2,
                () -> { firstTwo.incrementAndGet(); return false; });
        check(two.completedDepth() == 2, "depth 2 completed without interruption");
        AtomicInteger finalCheck = new AtomicInteger();
        Search.IterativeResult discarded = Search.searchIteratively(state, 3,
                () -> finalCheck.incrementAndGet() >= firstTwo.get());
        check(discarded.completedDepth() == 1, "final checkpoint discards timed-out result");
        check(discarded.move() == one.move() && discarded.score() == one.score(),
              "no partial result leaks");

        for (int budget : new int[]{0, 1, 5, 10, 50, 250, 2000}) {
            check(state.moves().contains(Agent.chooseMove(state, budget)),
                  "legal return for provisional budget " + budget);
        }
    }

    private static void preferredMoveTests() {
        // With O1 evaluation, c2b3 is best at depth 1 and ties c2c3 at depth 2.
        // Assert the preference without hard-coding a heuristic-dependent move.
        Game s = new Game(bit("c2") | bit("h7"), bit("b3") | bit("a4"), 2, 0, 0);
        Search.Result first = Search.searchAtDepth(s, 1, true);
        Search.Result second = Search.searchAtDepth(s, 2, true);
        Search.IterativeResult iterative = Search.searchIteratively(s, 2, () -> false);
        check(iterative.score() == second.score(), "root preference preserves optimal score");
        int previousValue = -Search.searchAtDepth(s.play(first.move()), 1, true).score();
        if (previousValue == second.score()) {
            check(iterative.move() == first.move(), "previous-depth best is first among tied moves");
        } else {
            check(iterative.move() != first.move(), "a stale preferred move cannot override a better score");
        }
    }

    private static void terminalTests() {
        Game alreadyWon = new Game(0, bit("a7"), 3, 0, 1);
        Game noMoves = new Game(0, bit("a7"), 0, 0, 0);
        check(Search.searchIteratively(alreadyWon, 5, () -> true).move() == -1,
              "already terminal");
        check(Search.searchIteratively(noMoves, 5, () -> true).move() == -1,
              "no legal moves");

        Game winInOne = new Game(bit("h7"), bit("a7"), 1, 0, 0);
        Search.IterativeResult win = Search.searchIteratively(winInOne, 8, () -> false);
        check(win.completedDepth() == 1, "stop once forced win proven");
        check(win.score() == 999999, "win has terminal score");
        check(winInOne.play(win.move()).winner() == 0, "winning move achieves second flag");

        boolean rejected = false;
        try { Search.searchIteratively(position(), 0, () -> false); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "invalid maximum depth rejected");
    }

    public static void main(String[] args) {
        completedDepthTests();
        cancellationTests();
        preferredMoveTests();
        terminalTests();
        System.out.println("O3 iterative deepening checks passed: " + passed);
    }
}
