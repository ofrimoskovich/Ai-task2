import java.util.*;
import java.util.function.*;
public class FixedDepthScreen {
    record Bot(String name, ToIntBiFunction<Game,Integer> move) {}
    record Outcome(int winner, int plies) {}
    static final Bot[] BOTS = {
        new Bot("base", (s,d)->Search.searchAtDepth(s,d,true).move()),
        new Bot("Race", (s,d)->SearchRace.searchAtDepth(s,d,true).move()),
        new Bot("Mobility",(s,d)->SearchMobility.searchAtDepth(s,d,true).move()),
        new Bot("Structure",(s,d)->SearchStructure.searchAtDepth(s,d,true).move()),
        new Bot("Fast",(s,d)->SearchFast.searchAtDepth(s,d,true).move()),
        new Bot("Defense",(s,d)->SearchDefense.searchAtDepth(s,d,true).move()),
        new Bot("Light",(s,d)->SearchLight.searchAtDepth(s,d,true).move())
    };
    static List<Game> states(long seed,int n) {
        Random r=new Random(seed); List<Game> set=new ArrayList<>();
        for(int j=0;set.size()<n;j++) {
            Game s=Game.START;
            int len=4 + (j%7)*4;
            for(int i=0;i<len && s.winner()<0;i++) {
                var moves=s.moves();s=s.play(moves.get(r.nextInt(moves.size())));
            }
            if(s.winner()<0 && s.moves().size()>1) set.add(s);
        }
        return set;
    }
    static Outcome game(Game s, Bot a,Bot b,int color,int depth) {
        int plies=0;
        while(s.winner()<0) {
            int m=(s.turn()==color?a:b).move.applyAsInt(s,depth);
            if(!s.moves().contains(m)) throw new AssertionError("illegal");
            s=s.play(m);plies++;
            if(plies>96)throw new AssertionError("too long");
        }
        return new Outcome(s.winner(),plies);
    }
    public static void main(String[] args) {
        List<Game> openings=states(123476,12);
        int depth=5;
        for(int i=1;i<BOTS.length;i++){
            Bot a=BOTS[i]; int w=0,white=0,black=0;
            long start=System.nanoTime(); 
            for(Game s:openings)for(int c=0;c<2;c++){
                Outcome o=game(s,a,BOTS[0],c,depth);
                if(o.winner==c){w++;if(c==0)white++;else black++;}
            }
            System.out.printf("%s %d/24 white=%d black=%d wall=%.2f%n",a.name,w,white,black,(System.nanoTime()-start)/1e9);
        }
    }
}
