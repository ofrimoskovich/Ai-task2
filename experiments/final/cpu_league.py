"""Paired, seeded CPU-clock games with original practice adapter. Linux only."""
import argparse, json, os, random, sys, tempfile
from contextlib import ExitStack
from pathlib import Path
p=argparse.ArgumentParser()
p.add_argument('--starter-dir',type=Path,required=True)
p.add_argument('--candidates',type=Path,required=True)
p.add_argument('--opponent',default='base')
p.add_argument('--names',nargs='+',required=True)
p.add_argument('--budget',type=int,default=2000)
p.add_argument('--seed',type=int,required=True)
p.add_argument('--positions',type=int,default=6)
p.add_argument('--include-practice',action='store_true')
p.add_argument('--out',type=Path,required=True)
a=p.parse_args()
sys.path.insert(0,str(a.starter_dir.resolve()))
from practice import prepare,Local,line,moves,winner,notation,play
HZ=os.sysconf('SC_CLK_TCK')
def cpu(pid):
    fields=Path(f'/proc/{pid}/stat').read_text().rsplit(')',1)[1].split()
    return (int(fields[11])+int(fields[12]))*1000/HZ
def positions():
    rng=random.Random(a.seed)
    out=[]
    if a.include_practice:
        out.extend([[],['e2e3','d7d6','b2b3','g7g6'],
             'b2b3 f7f6 b3b4 f6f5 b4b5 f5f4 b5b6 f4f3 b6a7 f3g2 a7a8 g2g1'.split(),
             'g2g3 c7c6 c2c3 g7g6 g3g4 c6c5 c3c4 g6g5'.split()])
    j=0
    while len(out)<a.positions+(4 if a.include_practice else 0):
        s=line([]); seq=[]
        n=4+4*(j%7); j+=1
        for _ in range(n):
            choices=moves(s)
            if not choices:break
            m=rng.choice(choices); seq.append(notation(m));s=play(s,m)
        if winner(s) is None and len(moves(s))>1:out.append(seq)
    return out
openings=positions()
rows=[]
def save():
    a.out.write_text(json.dumps({'seed':a.seed,'budget':a.budget,'openings':openings,'games':rows},indent=2))
with tempfile.TemporaryDirectory() as td:
    names=set(a.names+[a.opponent])
    cmds={n:prepare(a.candidates/n/'Agent.java',Path(td)/n) for n in sorted(names)}
    for name in a.names:
        for j,opening in enumerate(openings):
            for color in (0,1):
                s=line(opening); plies=[]; failure=None; reason=None
                with ExitStack() as st:
                    bots=[]; bases=[]
                    for n in ([name,a.opponent] if color==0 else [a.opponent,name]):
                        b=Local(cmds[n]);st.callback(b.close);bots.append(b);bases.append(cpu(b.p.pid))
                    while moves(s):
                        side=s[-1];b=bots[side]
                        remaining=int(a.budget-(cpu(b.p.pid)-bases[side]))
                        if remaining<=0:failure=side;reason='time exhausted';break
                        try:
                            m=b.ask(s,remaining)
                            if m not in moves(s):raise ValueError('illegal move')
                        except Exception as exc:failure=side;reason=str(exc);break
                        if cpu(b.p.pid)-bases[side]>a.budget:
                            failure=side;reason='time overrun';break
                        plies.append(notation(m)); s=play(s,m)
                    times=[cpu(b.p.pid)-base for b,base in zip(bots,bases)]
                    win=1-failure if failure is not None else winner(s)
                    row={'candidate':name,'opponent':a.opponent,'opening':j,'color':color,'winner':win,'cpu_ms':times,'failure':failure,'reason':reason,'moves':plies}
                    rows.append(row);save()
                    print(name,j,color,'W' if color==win else 'L',times,'failure',failure,flush=True)
        group=[r for r in rows if r['candidate']==name]
        print('SUMMARY',name,sum(r['winner']==r['color'] for r in group),'/',len(group),'peak CPU',max(r['cpu_ms'][r['color']] for r in group),'failures',sum(r['failure']==r['color'] for r in group),flush=True)
