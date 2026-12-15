import java.util.List;

/** Edit this class. The score is always relative to the current player. */
public final class Agent {
    private record Result(int value, int move) {}
    static int evaluate(Game s) {
        int score=100*(Long.bitCount(s.white())-Long.bitCount(s.black()))
            +160*(Integer.bitCount(s.whiteFlags())-Integer.bitCount(s.blackFlags()));
        return s.turn()==0 ? score : -score;
    }
    private static Result search(Game s, int depth,int alpha,int beta) {
        List<Integer> legal=s.moves();
        if(legal.isEmpty()) return new Result(-10000,-1);
        if(depth==0) return new Result(evaluate(s),-1);
        int best=-20000, choice=legal.get(0);
        for(int m:legal) {
            int value=-search(s.play(m),depth-1,-beta,-alpha).value();
            if(value>best) { best=value; choice=m; }
            alpha=Math.max(alpha,best);
            if(alpha>=beta) break;
        }
        return new Result(best,choice);
    }
    /** remainingMs is the available CPU time for the rest of this game. */
    public static int chooseMove(Game state,int remainingMs) {
        return search(state,2,-20000,20000).move();
    }
}
