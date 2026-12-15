import java.lang.management.ManagementFactory;
import com.sun.management.OperatingSystemMXBean;
class CpuProbe {
    public static void main(String[] args) {
        OperatingSystemMXBean bean=(OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        Game[] states=FixedDepthBench.states();
        for(int budget:new int[]{50,250,2000}){
            for(Game state:states) {
                if(state==null||state.winner()!=-1)continue;
                long a=bean.getProcessCpuTime();long w=System.nanoTime();
                int move=Agent.chooseMove(state,budget);
                long cpu=bean.getProcessCpuTime()-a;
                long wall=System.nanoTime()-w;
                if(!state.moves().contains(move))throw new AssertionError("illegal");
                System.out.printf("remaining=%d allocated=%d measured_cpu_ms=%.1f wall_ms=%.1f%n",budget,Search.allocateTimeMs(state,budget),cpu/1e6,wall/1e6);
            }
        }
    }
}
