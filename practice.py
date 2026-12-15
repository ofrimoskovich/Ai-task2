"""Local tools for trusted code only. Local clocks are estimates. Python 3.10+."""
import argparse, json, shutil, subprocess, sys, tempfile, time, queue, threading
from pathlib import Path
from contextlib import ExitStack
HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(HERE/'python'))
from game import START, board, moves, notation, parse, play, winner

def prepare(source, folder):
    """Compile/copy a single submission using our unmodified game and adapter."""
    source=Path(source).resolve()
    folder=Path(folder).resolve()
    folder.mkdir(exist_ok=True,parents=True)
    if source.name=='agent.py':
        for f in ['game.py','runner.py']: shutil.copyfile(HERE/'python'/f,folder/f)
        shutil.copyfile(source,folder/source.name)
        return [sys.executable,'-I','-B','-S',str(folder/'runner.py')]
    if source.name=='Agent.java':
        for f in ['Game.java','Runner.java']: shutil.copyfile(HERE/'java'/f,folder/f)
        shutil.copyfile(source,folder/source.name)
        subprocess.run(['javac','-proc:none','-encoding','UTF-8','-d',str(folder),
                        'Game.java','Runner.java','Agent.java'],cwd=folder,check=True,timeout=30)
        return ['java','-Xms16m','-Xmx192m','-XX:ActiveProcessorCount=1','-XX:+UseSerialGC',
                '-XX:TieredStopAtLevel=1','-cp',str(folder),'Runner']
    raise ValueError('Use a file called agent.py or Agent.java.')

def request(state,ms):
    return (' '.join(map(str,(*state,ms)))+'\n').encode('ascii')

def read_reply(process, seconds=12):
    replies = queue.Queue()
    def read():
        try:
            replies.put(process.stdout.readline(80))
        except (OSError, ValueError):
            replies.put(b"")
    threading.Thread(target=read, daemon=True).start()
    try:
        return replies.get(timeout=seconds)
    except queue.Empty:
        process.kill()
        process.wait()
        raise RuntimeError("Agent did not reply in time")

class Local:
    def __init__(self,cmd):
        self.p=subprocess.Popen(cmd,stdin=subprocess.PIPE,stdout=subprocess.PIPE,cwd=Path(cmd[-1]).parent if cmd[-1]!='Runner' else Path(cmd[-2]))
        self.remaining=2000
        if read_reply(self.p).strip()!=b'READY':
            self.close()
            raise RuntimeError('Agent failed to start')
    def close(self):
        if self.p.poll() is None:self.p.kill()
        self.p.wait()
        self.p.stdout.close()
        self.p.stdin.close()
    def ask(self,s,ms=None):
        start=time.perf_counter()
        self.p.stdin.write(request(s,max(1,int(self.remaining)) if ms is None else ms))
        self.p.stdin.flush()
        reply=read_reply(self.p).decode('ascii').strip()
        self.remaining-=(time.perf_counter()-start)*1000
        return parse(s,reply)

def line(seq):
    s=START
    for m in seq: s=play(s,parse(s,m))
    return s

def replay(g,show=False):
    s=line(g['start'])
    if show:print(board(s))
    for m in g['moves']:
        s=play(s,parse(s,m))
        if show:print('\n'+m+'\n'+board(s))
    if winner(s)!=g['winner'] or winner(s) is None:raise ValueError('Incorrect result')
    return winner(s)

def main():
    cli=argparse.ArgumentParser(description=__doc__)
    sub=cli.add_subparsers(dest='mode',required=True)
    sub.add_parser('check').add_argument('file')
    match=sub.add_parser('match')
    match.add_argument('first')
    match.add_argument('second')
    match.add_argument('--log',default='practice.json')
    show=sub.add_parser('replay')
    show.add_argument('log')
    show.add_argument('number',type=int)
    args=cli.parse_args()
    if args.mode=='replay':
        row=json.loads(Path(args.log).read_text(encoding='utf8'))[args.number-1]
        print(('White','Black')[replay(row,True)],'wins')
        return
    with tempfile.TemporaryDirectory() as temp:
        if args.mode=='check':
            cmd=prepare(args.file,Path(temp)/'candidate')
            subprocess.run(cmd+['--check'],check=True,timeout=30)
            bot=Local(cmd)
            try:
                for s in (START,line(['b2b3']), (1<<40|1<<47,1<<18,1,2,0),
                          (1<<40|1<<47,1<<18,2,2,0)):
                    print(board(s),'\nSelected',notation(bot.ask(s,250)))
            finally:bot.close()
            print('Legal moves OK. Official timing is checked separately.')
            return
        commands=[prepare(src,Path(temp)/str(i)) for i,src in enumerate((args.first,args.second))]
        openings=['','e2e3 d7d6 b2b3 g7g6','b2b3 f7f6 b3b4 f6f5 b4b5 f5f4 b5b6 f4f3 b6a7 f3g2 a7a8 g2g1',
                  'g2g3 c7c6 c2c3 g7g6 g3g4 c6c5 c3c4 g6g5']
        rows=[]
        first_wins=0
        for h in openings:
            for swapped in [0,1]:
                s=line(h.split())
                row={'start':h.split(),'first_color':swapped,'moves':[]}
                with ExitStack() as stack:
                    bots=[]
                    for i in (swapped,1-swapped):
                        bot=Local(commands[i])
                        stack.callback(bot.close)
                        bots.append(bot)
                    while moves(s):
                        m=bots[s[-1]].ask(s)
                        row['moves'].append(notation(m))
                        s=play(s,m)
                    row['winner']=winner(s)
                    row['wall_ms']=[round(2000-b.remaining) for b in bots]
                first_wins+=int(replay(row)==swapped)
                rows.append(row)
                print('Game',len(rows),'winner',('White','Black')[winner(s)],'wall ms',row['wall_ms'])
        Path(args.log).write_text(json.dumps(rows,indent=2),encoding='utf8')
        print('First agent wins',first_wins,'of',len(rows),'games. Saved',args.log)
if __name__=='__main__':main()
