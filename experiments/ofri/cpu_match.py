"""Local Linux CPU-clock comparison using supplied practice.py (without editing it).
Process CPU time is estimated using clock ticks; not official grader.
"""
import os, sys, tempfile, time, json
from contextlib import ExitStack
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from practice import prepare, Local, line, moves, winner
HZ=os.sysconf('SC_CLK_TCK')
def process_cpu_ms(pid):
    # fields following the closing ')' start with state (field 3).
    fields=Path(f'/proc/{pid}/stat').read_text().rsplit(')',1)[1].split()
    return (int(fields[11])+int(fields[12]))*1000/HZ
openings=['','e2e3 d7d6 b2b3 g7g6','b2b3 f7f6 b3b4 f6f5 b4b5 f5f4 b5b6 f4f3 b6a7 f3g2 a7a8 g2g1',
          'g2g3 c7c6 c2c3 g7g6 g3g4 c6c5 c3c4 g6g5']
from practice import parse, play
rows=[]
with tempfile.TemporaryDirectory() as temp:
    commands=[prepare(src,Path(temp)/str(i)) for i,src in enumerate(sys.argv[1:3])]
    for h in openings:
        for swapped in (0,1):
            state=line(h.split())
            with ExitStack() as stack:
                bots=[]; bases=[]
                for i in (swapped,1-swapped):
                    bot=Local(commands[i]);stack.callback(bot.close);bots.append(bot)
                    bases.append(process_cpu_ms(bot.p.pid))
                failed=None; plies=0
                while moves(state):
                    turn=state[-1]; bot=bots[turn]
                    used=process_cpu_ms(bot.p.pid)-bases[turn]
                    remaining=max(0,int(2000-used))
                    if remaining<=0: failed=turn;break
                    try: move=bot.ask(state,remaining)
                    except Exception: failed=turn;break
                    if process_cpu_ms(bot.p.pid)-bases[turn]>2000: failed=turn;break
                    state=play(state,move);plies+=1
                scores=[round(process_cpu_ms(b.p.pid)-base,1) for b,base in zip(bots,bases)]
                win=1-failed if failed is not None else winner(state)
                row={'first_color':swapped,'winner':win,'cpu_ms_white_black':scores,'failed_color':failed,'plies':plies}
                rows.append(row);print(row,flush=True)
print('First agent wins',sum(r['winner']==r['first_color'] for r in rows),'of',len(rows),'games.')
Path('tuned_cpu_match.json').write_text(json.dumps(rows,indent=2))
