import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Small O1 integration check; not a replacement for SearchTest/EvaluationTest. */
public final class ContractSmokeTest {
    private static int passed;

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        passed++;
    }

    public static void main(String[] args) {
        Game start = Game.START;
        List<Integer> legal = start.moves();
        List<Integer> snapshot = List.copyOf(legal);
        int preferred = legal.get(legal.size() - 1);
        int[] ordered = Evaluation.orderMoves(start, legal, preferred);
        Set<Integer> actual = new HashSet<>();
        for (int move : ordered) actual.add(move);
        check(ordered.length == legal.size() && actual.equals(new HashSet<>(legal)),
              "ordering is a permutation");
        check(ordered[0] == preferred, "legal preferred move first");
        check(legal.equals(snapshot), "input list unchanged");
        check(Arrays.stream(Evaluation.orderMoves(start, legal, -1)).allMatch(legal::contains),
              "no preferred sentinel added");
        check(Evaluation.orderMoves(start, List.of(), -1).length == 0, "empty ordering");

        Game position = new Game(1L << 8, (1L << 48) | (1L << 49), 1, 0, 0);
        Game flippedTurn = new Game(position.white(), position.black(),
                                    position.whiteFlags(), position.blackFlags(), 1);
        check(Evaluation.evaluate(start) == 0, "symmetric opening");
        check(Evaluation.evaluate(position) == -Evaluation.evaluate(flippedTurn),
              "side-to-move score");
        check(Math.abs(Evaluation.evaluate(position)) <= 10_000, "bounded evaluation");

        check(legal.contains(Agent.chooseMove(start, 2000)), "Agent produces legal move");
        Search.Result plain = Search.searchAtDepth(start, 2, false);
        Search.Result sorted = Search.searchAtDepth(start, 2, true);
        check(plain.score() == sorted.score(), "equal fixed-depth scores");
        check(plain.visitedNodes() > 1 && sorted.visitedNodes() > 1, "node count");
        check(legal.contains(plain.move()) && legal.contains(sorted.move()), "search legal moves");
        Game terminal = new Game(0, 1L << 48, 0, 0, 0);
        check(Search.chooseMove(terminal, 100) == -1, "no move sentinel");
        Game winInOne = new Game(1L << 55, 1L << 48, 1, 0, 0);
        int winningMove = Search.searchAtDepth(winInOne, 1, false).move();
        check(winInOne.play(winningMove).winner() == 0, "second flag win");
        System.out.println("O1 contract smoke checks passed: " + passed);
    }
}
