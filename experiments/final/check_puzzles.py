"""Evaluate exact local oracle corpus with a fresh process per test, 250 ms input."""
import argparse,os,sys,tempfile
from pathlib import Path
p=argparse.ArgumentParser()
p.add_argument('--starter-dir',type=Path,required=True)
p.add_argument('--agent',type=Path,required=True)
p.add_argument('--corpus',type=Path,required=True)
a=p.parse_args()
sys.path.insert(0,str(a.starter_dir.resolve()))
from practice import prepare,Local,notation
HZ=os.sysconf('SC_CLK_TCK')
def cpu(pid):
    f=Path(f'/proc/{pid}/stat').read_text().rsplit(')',1)[1].split()
    return (int(f[11])+int(f[12]))*1000/HZ
wins=0;peak=0;errors=0;n=0
with tempfile.TemporaryDirectory() as temp:
    cmd=prepare(a.agent,Path(temp))
    for n,line in enumerate(a.corpus.read_text().splitlines(),1):
        w,b,wf,bf,t,answers,depth,nodes=line.split()
        state=tuple(map(int,(w,b,wf,bf,t)))
        bot=Local(cmd)
        try:
            before=cpu(bot.p.pid); got=notation(bot.ask(state,250)); ms=cpu(bot.p.pid)-before
            passed=got in answers.split(',') and ms<=250
            wins+=passed;peak=max(peak,ms)
            print(n,got,answers,ms,passed,flush=True)
        except Exception as e:
            print(n,'ERROR',e,flush=True);errors+=1
        finally:bot.close()
print(f'{wins}/{n} peak CPU={peak} ms; errors={errors}')
