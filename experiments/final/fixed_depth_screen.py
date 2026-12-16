"""Reproduce the fixed-depth weight screen (same depth, positions, colors)."""
import argparse,re,subprocess,sys, tempfile
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
p=argparse.ArgumentParser();p.add_argument('--baseline',type=Path,required=True);a=p.parse_args()
weights={'Race':(850,4,85,5,15,2),'Mobility':(650,4,45,20,20,2),
         'Structure':(650,3,70,8,20,4),'Fast':(500,7,50,8,15,3),
         'Defense':(650,3,45,12,35,2),'Light':(500,3,35,8,20,2)}
def rename(s,search,ev):
    return re.sub(r'\bEvaluation\b',ev,re.sub(r'\bSearch\b',search,s))
with tempfile.TemporaryDirectory() as tmp:
    t=Path(tmp)
    es=(a.baseline/'dev/Evaluation.java').read_text(encoding='utf8')
    ss=(a.baseline/'dev/Search.java').read_text(encoding='utf8')
    (t/'Evaluation.java').write_text(es,encoding='utf8')
    (t/'Search.java').write_text(ss,encoding='utf8')
    for name,vals in weights.items():
        s=es
        for k,v in zip(('FLAGS','ADVANCEMENT','MISSING_FRONT','MOBILITY','THREAT'),vals):
            s=re.sub(r'(W_'+k+r' = )\d+',rf'\g<1>{v}',s)
        s=s.replace('(passed ? 2 : 0)',f'(passed ? {vals[-1]} : 0)')
        (t/('Eval'+name+'.java')).write_text(re.sub(r'\bEvaluation\b','Eval'+name,s),encoding='utf8')
        (t/('Search'+name+'.java')).write_text(rename(ss,'Search'+name,'Eval'+name),encoding='utf8')
    import shutil
    javac=['javac'] if shutil.which('javac') else ['java','-m','jdk.compiler/com.sun.tools.javac.Main']
    subprocess.run(javac+['-encoding','UTF-8','-d',tmp,str(ROOT/'java/Game.java'),
      str(Path(__file__).with_name('FixedDepthScreen.java'))]+[str(f) for f in t.glob('*.java')],check=True)
    subprocess.run(['java','-Xms16m','-Xmx192m','-XX:ActiveProcessorCount=1','-XX:+UseSerialGC','-XX:TieredStopAtLevel=1','-cp',tmp,'FixedDepthScreen'],check=True)
