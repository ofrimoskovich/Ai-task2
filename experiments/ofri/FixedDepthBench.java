import java.util.*;
class FixedDepthBench {
    static Game[] states() {
        Game[] states = new Game[4]; states[0] = Game.START;
        Game s = Game.START; Random r = new Random(12345);
        for (int i = 1; i <= 24; i++) {
            if (s.winner() != -1) break;
            var moves = s.moves(); s = s.play(moves.get(r.nextInt(moves.size())));
            if (i % 8 == 0) states[i / 8] = s;
        }
        return states;
    }
    public static void main(String[] args) {
        Game[] states = states();
        long[] times = new long[11];
        long nodes = 0, score = 0;
        for (int round = -5; round < times.length; round++) {
            long start = System.nanoTime(); long n = 0, sc = 0;
            for (int rep = 0; rep < 20; rep++) for (Game s : states) {
                if (s == null || s.winner() != -1) continue;
                Search.Result x = Search.searchAtDepth(s, 5, false);
                n += x.visitedNodes(); sc += x.score();
            }
            long duration = System.nanoTime() - start;
            if (round >= 0) { times[round] = duration; nodes = n; score = sc; }
        }
        Arrays.sort(times);
        System.out.printf("depth=5 batch_nodes=%d score_sum=%d median_wall_ms=%.3f%n",
                nodes, score, times[times.length / 2] / 1e6);
    }
}
