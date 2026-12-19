"""Generate the exact controlled variants from checked-out baseline and final source.
Run with --baseline pointing to the reviewed 73d05b0 snapshot (not the final tree).
No source files are modified; use a disposable output directory outside tracked files.
"""
import argparse, re, shutil, sys, tempfile
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'tools'))
from build_agent import assemble
p=argparse.ArgumentParser()
p.add_argument('--baseline',type=Path,required=True)
p.add_argument('--ofri',type=Path)
p.add_argument('--out',type=Path,required=True)
args=p.parse_args()
weights={
 'table':(650,4,45,5,15,2),'mobility':(650,4,45,20,20,2),
 'light':(500,3,35,8,20,2),'race':(850,4,85,5,15,2),
 'table_more':(650,4,45,5,15,2),'mobility_more':(650,4,45,20,20,2),
 'structure':(650,3,70,8,20,4),'fast':(500,7,50,8,15,3),
 'defense':(650,3,45,12,35,2),
}
def write(name,source):
    path=args.out/name/'Agent.java'
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(source,encoding='utf8')
write('base',assemble(args.baseline))
if args.ofri:write('ofri',assemble(args.ofri))
write('starter',(args.baseline/'java/Agent.java').read_text(encoding='utf8'))
write('final',assemble(ROOT))
for name,vals in weights.items():
    with tempfile.TemporaryDirectory() as td:
        root=Path(td);shutil.copytree(ROOT/'dev',root/'dev')
        p=root/'dev/Evaluation.java'
        s=(args.baseline/'dev/Evaluation.java').read_text(encoding='utf8')
        for k,v in zip(('FLAGS','ADVANCEMENT','MISSING_FRONT','MOBILITY','THREAT'),vals):
            s=re.sub(r'(W_'+k+r' = )\d+',rf'\g<1>{v}',s)
        s=s.replace('(passed ? 2 : 0)',f'(passed ? {vals[-1]} : 0)')
        p.write_text(s,encoding='utf8')
        p=root/'dev/Search.java';s=p.read_text(encoding='utf8')
        # Restore the original cap before applying the specific variant.
        s=s.replace('Math.min(400, (int) (share * 1.35))','Math.min(300, share)')
        if name.endswith('_more'):
            s=s.replace('Math.min(300, share)','Math.min(400, (int) (share * 1.35))')
        p.write_text(s,encoding='utf8')
        write(name,assemble(root))
