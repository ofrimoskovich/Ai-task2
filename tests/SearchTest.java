import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * O2 search correctness tests. The oracle uses explicit MAX/MIN and Game.winner()
 * independently of Negamax and does not prune any branch.
 */
public final class SearchTest {
    private static final int WIN = 1_000_000;
    private static final int INF = 2_000_000;
    private static int passed;
    private static int comparisons;
    private static long oracleNodes;
    private static long alphaBetaNodes;

    private record Oracle(int score, long nodes) {}

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        passed++;
    }

    private static long bit(String square) {
        int col = square.charAt(0) - 'a';
        int row = square.charAt(1) - '1';
        return 1L << (8 * row + col);
    }

    private static long pieces(String... squares) {
        long result = 0;
        for (String square : squares) result |= bit(square);
        return result;
    }

    private static Game position(int turn, int whiteFlags, int blackFlags,
                                 long white, long black) {
        return new Game(white, black, whiteFlags, blackFlags, turn);
    }

    private static Oracle minimax(Game state, int depth, int ply, int rootSide) {
        int winner = state.winner();
        if (winner != -1) {
            return new Oracle(winner == rootSide ? WIN - ply : -WIN + ply, 1);
        }
        if (depth == 0) {
            int sideScore = Evaluation.evaluate(state);
            return new Oracle(state.turn() == rootSide ? sideScore : -sideScore, 1);
        }

        boolean max = state.turn() == rootSide;
        int score = max ? -INF : INF;
        long nodes = 1;
        for (int move : state.moves()) {
            Oracle child = minimax(state.play(move), depth - 1, ply + 1, rootSide);
            score = max ? Math.max(score, child.score()) : Math.min(score, child.score());
            nodes += child.nodes();
        }
        return new Oracle(score, nodes);
    }

    private static void compareWithOracle(Game state, int depth, String label) {
        Oracle expected = minimax(state, depth, 0, state.turn());
        for (boolean ordered : new boolean[]{false, true}) {
            Search.Result actual = Search.searchAtDepth(state, depth, ordered);
            String test = label + " depth=" + depth + " ordered=" + ordered;
            check(actual.score() == expected.score(), "score mismatch: " + test);
            check(actual.visitedNodes() >= 1 && actual.visitedNodes() <= expected.nodes(),
                  "invalid node count: " + test);
            if (state.winner() != -1) {
                check(actual.move() == -1, "terminal move: " + test);
                check(actual.visitedNodes() == 1, "terminal node count: " + test);
            } else {
                check(state.moves().contains(actual.move()), "illegal move: " + test);
                Oracle selected = minimax(state.play(actual.move()), depth - 1,
                                          1, state.turn());
                check(selected.score() == expected.score(), "nonoptimal move: " + test);
            }
            check(actual.equals(Search.searchAtDepth(state, depth, ordered)),
                  "nondeterministic result or stale count: " + test);
            comparisons++;
            oracleNodes += expected.nodes();
            alphaBetaNodes += actual.visitedNodes();
        }
    }

    private static void targetedTests() {
        Game start = Game.START;
        check(start.moves().contains(Search.chooseMove(start, 2000)), "opening legal move");

        boolean rejected = false;
        try { Search.searchAtDepth(start, 0, false); }
        catch (IllegalArgumentException ex) { rejected = true; }
        check(rejected, "root depth zero must be rejected");

        Game whiteWins = position(0, 1, 0, pieces("h7"), pieces("a7"));
        Search.Result w = Search.searchAtDepth(whiteWins, 1, false);
        check(Game.notation(w.move()).equals("h7h8"), "white second flag");
        check(w.score() == WIN - 1, "white win at depth cutoff");

        Game blackWins = position(1, 0, 2, pieces("h2"), pieces("a2"));
        Search.Result b = Search.searchAtDepth(blackWins, 1, true);
        check(Game.notation(b.move()).equals("a2a1"), "black second flag");
        check(b.score() == WIN - 1, "black win at depth cutoff");

        Game noMoves = position(0, 0, 0, 0, pieces("a7"));
        check(Search.chooseMove(noMoves, 2000) == -1, "no legal move sentinel");
        check(Search.searchAtDepth(noMoves, 4, true).score() == -WIN, "no move loss");

        Game captureLast = position(0, 0, 0, pieces("a3"), pieces("b4"));
        Search.Result capture = Search.searchAtDepth(captureLast, 1, false);
        check(Game.notation(capture.move()).equals("a3b4"), "capture last enemy");
        check(capture.score() == WIN - 1, "opponent has no moves at depth cutoff");

        Game blackCapture = position(1, 0, 0, pieces("b5"), pieces("a6"));
        check(Search.searchAtDepth(blackCapture, 1, false).score() == WIN - 1,
              "black capture last enemy");

        Game repeatedFlag = position(0, 1, 0, pieces("a7", "h2"), pieces("f7"));
        Game afterRepeated = repeatedFlag.play(64 * 48 + 56);
        check(afterRepeated.whiteFlags() == 1 && afterRepeated.winner() == -1,
              "same flag is not second flag");
        compareWithOracle(repeatedFlag, 3, "repeated flag");

        // White can prevent Black's impending second flag by capturing a3 now.
        Game threat = position(0, 0, 2, pieces("b2", "h2"), pieces("a3", "h7"));
        Search.Result defend = Search.searchAtDepth(threat, 4, false);
        check(Game.notation(defend.move()).equals("b2a3"), "prevent opposing flag threat");
        compareWithOracle(threat, 4, "defend flag threat");

        Game fastWin = position(0, 2, 2, pieces("a6", "b7"), pieces("f3", "f6"));
        Search.Result fast = Search.searchAtDepth(fastWin, 6, false);
        check(Game.notation(fast.move()).equals("b7b8") && fast.score() == WIN - 1,
              "prefer win in one over win in three");
        compareWithOracle(fastWin, 6, "prefer faster forced win");

        Game slowLoss = position(0, 1, 1, pieces("b2", "a7"), pieces("b6", "e6"));
        Search.Result slow = Search.searchAtDepth(slowLoss, 6, true);
        check(Game.notation(slow.move()).equals("b2b3") && slow.score() == -WIN + 6,
              "prefer loss in six over loss in four");
        compareWithOracle(slowLoss, 6, "delay forced loss");

        Game whiteTerminal = position(1, 3, 0, 0, pieces("e7"));
        Game blackTerminal = position(0, 0, 3, pieces("e2"), 0);
        Game winnerToMove = position(0, 3, 0, 0, pieces("e7"));
        compareWithOracle(whiteTerminal, 1, "white terminal");
        compareWithOracle(blackTerminal, 1, "black terminal");
        compareWithOracle(winnerToMove, 1, "terminal winner to move");
        compareWithOracle(noMoves, 1, "no moves");
        compareWithOracle(whiteWins, 3, "white win");
        compareWithOracle(blackWins, 3, "black win");
        compareWithOracle(captureLast, 3, "capture last");
        compareWithOracle(blackCapture, 3, "black capture last");
    }

    private static void sampledPositions() {
        // Fixed seed gives reproducible states reached only through legal moves.
        Random random = new Random(20261215);
        List<Game> states = new ArrayList<>();
        states.add(Game.START);
        for (int game = 0; game < 10; game++) {
            Game s = Game.START;
            int ply = 0;
            while (s.winner() == -1 && ply < 28) {
                List<Integer> legal = s.moves();
                s = s.play(legal.get(random.nextInt(legal.size())));
                ply++;
                if (ply % 4 == 1 || ply % 4 == 2) states.add(s);
            }
        }
        for (int i = 0; i < states.size(); i++) {
            for (int depth = 1; depth <= 3; depth++) {
                compareWithOracle(states.get(i), depth, "sample " + i);
            }
        }

        Oracle full = minimax(Game.START, 4, 0, 0);
        Search.Result pruned = Search.searchAtDepth(Game.START, 4, false);
        check(full.score() == pruned.score(), "opening depth 4 score");
        check(pruned.visitedNodes() < full.nodes(), "alpha-beta must strictly prune opening");
        System.out.printf("Opening depth 4: full=%d, alpha-beta=%d, score=%d%n",
                          full.nodes(), pruned.visitedNodes(), pruned.score());
        System.out.printf("Oracle comparisons=%d; full nodes=%d; alpha-beta nodes=%d%n",
                          comparisons, oracleNodes, alphaBetaNodes);
    }

    public static void main(String[] args) {
        targetedTests();
        sampledPositions();
        System.out.println("O2 search checks passed: " + passed);
    }
}
