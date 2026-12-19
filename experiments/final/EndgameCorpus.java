import java.util.*;

/** Local exact terminal Minimax corpus generator; no heuristic and no access to grader positions. */
public final class EndgameCorpus {
    private static final int WIN=1_000, LIMIT=250_000;
    private static final class TooLarge extends RuntimeException {
        private static final long serialVersionUID=1L;
    }
    private static int expand;
    private static int solve(Game s, Map<Game,Integer> memo) {
        Integer value=memo.get(s);
        if(value!=null)return value;
        if(++expand>LIMIT)throw new TooLarge();
        int w=s.winner();
        if(w>=0)return w==s.turn()?WIN:-WIN;
        int best=-WIN-1;
        for(int m:s.moves()){
            int score=-solve(s.play(m),memo);
            if(score>0)score--;else if(score<0)score++;
            if(score>best)best=score;
        }
        memo.put(s,best);return best;
    }
    private static int distance(Game s) {
        int d=0;long w=s.white(),b=s.black();
        while(w!=0){d+=7-(Long.numberOfTrailingZeros(w)>>>3);w&=w-1;}
        while(b!=0){d+=Long.numberOfTrailingZeros(b)>>>3;b&=b-1;}
        return d;
    }
    public static void main(String[] args) {
        int target=args.length==0?32:Integer.parseInt(args[0]);
        Random r=new Random(8128603L);
        Set<Game> used=new HashSet<>();
        int found=0;
        for(int trial=0;trial<100000 && found<target;trial++){
            Game s=Game.START;
            while(s.winner()<0){
                List<Integer> legal=s.moves();
                if(distance(s)<=22 && legal.size()>1 && used.add(s)){
                    expand=0;
                    try{
                        Map<Game,Integer> memo=new HashMap<>();
                        List<String> winning=new ArrayList<>();
                        int best=-WIN-1;
                        for(int m:legal){
                            int v=-solve(s.play(m),memo);
                            if(v>0){v--;winning.add(Game.notation(m));}else if(v<0)v++;
                            best=Math.max(best,v);
                        }
                        int mate=WIN-best;
                        if(!winning.isEmpty() && winning.size()<legal.size() && mate>=5){
                            System.out.printf("%d %d %d %d %d %s %d %d%n",
                               s.white(),s.black(),s.whiteFlags(),s.blackFlags(),s.turn(),
                               String.join(",",winning),mate,expand);
                            found++;
                            break;
                        }
                    }catch(TooLarge ignored){/* do not label without exact solution */}
                }
                s=s.play(legal.get(r.nextInt(legal.size())));
            }
        }
        if(found!=target)throw new AssertionError("Only generated "+found);
    }
}
